package com.newtube.mobile.ui.playback;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.app.Activity;
import android.media.session.MediaController;
import android.media.session.MediaSession;
import com.newtube.mobile.audio.SwitchAudioOutput;
import java.lang.ref.WeakReference;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Bitmap;
import android.os.Binder;
import android.os.IBinder;
import android.os.Handler;
import android.os.Looper;
import android.support.v4.media.MediaMetadataCompat;
import android.support.v4.media.session.MediaSessionCompat;
import android.support.v4.media.session.PlaybackStateCompat;
import android.text.TextUtils;

import androidx.annotation.Nullable;
import androidx.core.app.ServiceCompat;
import androidx.core.content.ContextCompat;
import androidx.media3.common.ForwardingPlayer;
import androidx.media3.common.Player;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.ui.PlayerNotificationManager;

import com.bumptech.glide.Glide;
import com.bumptech.glide.request.target.CustomTarget;
import com.bumptech.glide.request.transition.Transition;
import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.sharedutils.mylogger.Log;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.PlaybackPresenter;
import com.liskovsoft.smartyoutubetv2.common.utils.ClickbaitRemover;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;
import com.liskovsoft.smartyoutubetv2.tv.R;

/**
 * Lightweight foreground service that keeps audio playing when {@link MobilePlaybackActivity} is
 * backgrounded or the screen turns off, and drives the lock-screen / media notification.
 *
 * <p>It does NOT own a player - it reuses the single media3 {@link ExoPlayer} instance created by
 * {@link MobilePlaybackActivity} (handed over through {@link #attachPlayer}). Media3 has no
 * {@code MediaSessionConnector}, so this wires the live player to:
 * <ul>
 *   <li>a {@link MediaSessionCompat} synced by a small inline connector (transport callbacks
 *       routed to the player, prev/next to the reused {@link PlaybackPresenter} queue, playback
 *       state pushed on every player event), and</li>
 *   <li>a media3 {@link PlayerNotificationManager} whose notification listener promotes/demotes
 *       this service to/from the foreground so audio survives on API 34+. The player handed to it
 *       is wrapped in a {@link ForwardingPlayer} that always advertises prev/next and forwards
 *       them to the presenter's queue (our player only ever holds one MediaItem).</li>
 * </ul>
 *
 * <p>The service is bound + started by the Activity while it is in the foreground (the player is
 * created on a visible screen), so the FIRST {@code startForeground} is always reached from the
 * foreground. A RE-attach (engine restart while backgrounded, e.g. a network flap) must not forfeit
 * that grant: {@link #attachPlayer} suppresses the teardown that swapping players would otherwise
 * trigger, and {@code startForeground} is additionally guarded against
 * {@code ForegroundServiceStartNotAllowedException} (API 31+) - see the notification listener.
 * On real finish the Activity calls {@link #detachPlayer()} which clears the player (cancelling
 * the notification -> stopForeground) before the player itself is released.
 */
public class MobilePlaybackService extends Service {

    private static final String TAG = MobilePlaybackService.class.getSimpleName();

    public static final String CHANNEL_ID = "newtube_playback_channel";
    private static final int NOTIFICATION_ID = 41337;
    // Bounds one interruption even if recovery repeatedly replaces or buffers the source.
    // The existing connectivity retry ladder takes up to about eight minutes.
    static final long FOREGROUND_RECOVERY_LIMIT_MS = 9 * 60_000L;
    /** Cap the notification/lock-screen art at a sane size instead of decoding the full-res image. */
    // hqdefault is 480px wide; asking for 512 forced a much larger CDN rendition for a tiny icon.
    private static final int ART_SIZE_PX = 480;

    private static final long SESSION_ACTIONS = PlaybackStateCompat.ACTION_PLAY
            | PlaybackStateCompat.ACTION_PAUSE
            | PlaybackStateCompat.ACTION_PLAY_PAUSE
            | PlaybackStateCompat.ACTION_SEEK_TO
            | PlaybackStateCompat.ACTION_SKIP_TO_NEXT
            | PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS
            | PlaybackStateCompat.ACTION_STOP;

    private final IBinder mBinder = new LocalBinder();

    private PlayerNotificationManager mNotificationManager;
    private MediaSessionCompat mMediaSession;
    private static WeakReference<MobilePlaybackService> sVolumeService = new WeakReference<>(null);
    private static WeakReference<Activity> sVolumeActivity = new WeakReference<>(null);
    private MediaController mPlatformVolumeController;

    public static void bindActivityVolume(Activity activity) {
        sVolumeActivity = new WeakReference<>(activity);
        MobilePlaybackService service = sVolumeService.get();
        activity.setMediaController(SwitchAudioOutput.isSelected(activity) && service != null
                ? service.mPlatformVolumeController : null);
    }

    public static void clearActivityVolume(Activity activity) {
        if (sVolumeActivity.get() == activity) sVolumeActivity.clear();
        activity.setMediaController(null);
    }
    private android.content.SharedPreferences mSwitchPreferences;
    private android.content.SharedPreferences.OnSharedPreferenceChangeListener mSwitchVolumeListener;
    private androidx.media.VolumeProviderCompat mSwitchVolumeProvider;
    private PlaybackPresenter mPresenter;
    // Reused player instance (owned by the Activity).
    private ExoPlayer mPlayer;
    private Player mNotificationPlayer;
    private Player.Listener mSessionSyncListener;
    private boolean mIsForeground;
    private Notification mForegroundNotification;
    private boolean mRetainingForeground;
    private boolean mRestoredForegroundNotification;
    private boolean mRecoveryTimedOut;
    private Runnable mDiscardShortcutLookup;
    private final Handler mForegroundHandler = new Handler(Looper.getMainLooper());
    private final Runnable mExpireForeground = () -> {
        if (mDiscardShortcutLookup != null && mPlayer != null && mPlayer.isPlaying()) {
            // The scan expired, but the previous playlist still owns a live notification.
            discardShortcutLookup();
            clearForegroundTimeout();
            return;
        }
        mRecoveryTimedOut = true;
        abandonPlaybackRecovery();
    };
    /**
     * A new player is being attached over an old one: the old notification's cancel callback must
     * not stopForeground/stopSelf, or the new player's first ongoing notification would call
     * startForeground from the background (API 31+ crash).
     */
    private boolean mReattaching;

    private final NotificationArtwork<Bitmap> mArtwork = new NotificationArtwork<>();
    // Held so it can be cleared from Glide on release (avoids the leaked SIZE_ORIGINAL target).
    private CustomTarget<Bitmap> mArtTarget;

    public class LocalBinder extends Binder {
        public MobilePlaybackService getService() {
            return MobilePlaybackService.this;
        }
    }

    /**
     * Context that forces {@link Context#RECEIVER_NOT_EXPORTED} on any 2-arg
     * {@code registerReceiver} call {@link PlayerNotificationManager} makes internally. media3
     * 1.4 is targetSdk-34 aware on its own, but the wrapper is proven on this codebase and
     * harmless, so it stays as belt-and-braces (see the legacy service for the full history).
     */
    private static class NotificationContextWrapper extends ContextWrapper {
        NotificationContextWrapper(Context base) {
            super(base);
        }

        @Override
        public Context getApplicationContext() {
            Context appContext = super.getApplicationContext();
            return appContext == getBaseContext() ? this : new NotificationContextWrapper(appContext);
        }

        @Override
        public Intent registerReceiver(@Nullable BroadcastReceiver receiver, IntentFilter filter) {
            return ContextCompat.registerReceiver(
                    getBaseContext(), receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED);
        }
    }

    /**
     * The single-MediaItem player can't advertise a queue, so prev/next would never show.
     * Advertise them unconditionally and forward to the shared suggestions queue.
     */
    private class QueueForwardingPlayer extends ForwardingPlayer {
        QueueForwardingPlayer(Player player) {
            super(player);
        }

        @Override
        public boolean isCommandAvailable(int command) {
            if (command == COMMAND_SEEK_TO_NEXT || command == COMMAND_SEEK_TO_PREVIOUS
                    || command == COMMAND_SEEK_TO_NEXT_MEDIA_ITEM || command == COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM) {
                return true;
            }
            return super.isCommandAvailable(command);
        }

        @Override
        public Commands getAvailableCommands() {
            return super.getAvailableCommands().buildUpon()
                    .addAll(COMMAND_SEEK_TO_NEXT, COMMAND_SEEK_TO_PREVIOUS,
                            COMMAND_SEEK_TO_NEXT_MEDIA_ITEM, COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
                    .build();
        }

        @Override
        public void seekToNext() {
            skipToNext();
        }

        @Override
        public void seekToNextMediaItem() {
            skipToNext();
        }

        @Override
        public void seekToPrevious() {
            skipToPrevious();
        }

        @Override
        public void seekToPreviousMediaItem() {
            skipToPrevious();
        }

        @Override
        public void play() {
            restartSleepTimer();
            super.play();
            notifyPlayClicked();
        }

        @Override
        public void pause() {
            restartSleepTimer();
            super.pause();
        }

        @Override
        public int getPlaybackState() {
            int state = super.getPlaybackState();
            // Keep Media3's actions registered while the replacement has no timeline yet.
            return state == STATE_IDLE && mIsForeground && hasPlaybackIntent()
                    ? STATE_BUFFERING : state;
        }

        /**
         * media3's play action calls {@code prepare()} first when the player is IDLE, which after a
         * fatal error would replay the very media source that just died (stale signed URLs, and on
         * the offline path an immediate re-error). The app owns error recovery - {@link
         * #notifyPlayClicked} reaches ErrorFixerController, which remints the URLs and reloads - so
         * hand IDLE over to it instead. A non-IDLE prepare is a normal one and passes through.
         */
        @Override
        public void prepare() {
            if (getWrappedPlayer().getPlaybackState() == Player.STATE_IDLE && mPresenter != null
                    && (getPlayerError() != null || getMediaItemCount() == 0)) {
                notifyPlayClicked();
                return;
            }
            super.prepare();
        }
    }

    /**
     * Route a transport-control play into the presenter, not just the player. The player itself is
     * IDLE after a fatal error (a lost connection in a tunnel, a lift, the metro), so
     * {@code setPlayWhenReady(true)} is a no-op there and the notification's play button used to be
     * dead - the only recovery was opening the app and tapping the in-player button.
     * ErrorFixerController turns this into a manual retry; it is a no-op during healthy playback.
     */
    private void notifyPlayClicked() {
        if (mPresenter != null) {
            Player player = mPlayer;
            Utils.post(() -> {
                if (mPlayer == player && mPresenter != null && player.getPlayWhenReady()) {
                    mPresenter.onPlayClicked();
                }
            });
        }
    }

    private void restartSleepTimer() {
        if (mPresenter != null) {
            mPresenter.restartSleepTimer();
        }
    }

    private void skipToNext() {
        restartSleepTimer();
        if (mPresenter != null) {
            Utils.post(() -> mPresenter.onNextClicked());
        }
    }

    private void skipToPrevious() {
        restartSleepTimer();
        if (mPresenter != null) {
            Utils.post(() -> mPresenter.onPreviousClicked());
        }
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return mBinder;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        // The Activity keeps the service bound; nothing to do on plain start.
        return START_NOT_STICKY;
    }

    /**
     * Attach the reused player. Sets up the media session + notification. Safe to call once per
     * player instance; a second call re-attaches (used when the engine is restarted).
     */
    public void attachPlayer(ExoPlayer player, PlaybackPresenter presenter, PendingIntent contentIntent) {
        if (player == null) {
            return;
        }

        // Re-attach cleanly if something was already wired. mReattaching keeps the foreground
        // grant alive across the swap: setPlayer(null) inside releaseInternal synchronously fires
        // onNotificationCancelled, whose usual stopForeground+stopSelf would demote the service
        // right before the new player re-posts the (same-id) notification.
        detachForReplacement();

        mPresenter = presenter;
        mPlayer = player;
        mNotificationPlayer = new QueueForwardingPlayer(player);

        mMediaSession = new MediaSessionCompat(getApplicationContext(), getPackageName());
        mMediaSession.setCallback(new MediaSessionCompat.Callback() {
            @Override
            public void onPlay() {
                restartSleepTimer();
                if (mPlayer != null) {
                    if (mPlayer.getPlaybackState() == Player.STATE_IDLE
                            && mPlayer.getPlayerError() == null && mPlayer.getMediaItemCount() > 0) {
                        mPlayer.prepare();
                    }
                    mPlayer.setPlayWhenReady(true);
                }
                // Lock screen / headset / Android Auto reach the session, not the notification's
                // own player wrapper - both need the dead-state retry (see notifyPlayClicked).
                notifyPlayClicked();
            }

            @Override
            public void onPause() {
                restartSleepTimer();
                if (mPlayer != null) {
                    mPlayer.setPlayWhenReady(false);
                }
            }

            @Override
            public void onSeekTo(long pos) {
                restartSleepTimer();
                if (mPlayer != null) {
                    mPlayer.seekTo(pos);
                }
            }

            @Override
            public void onSkipToNext() {
                skipToNext();
            }

            @Override
            public void onSkipToPrevious() {
                skipToPrevious();
            }

            @Override
            public void onStop() {
                restartSleepTimer();
                stopPlayback();
            }
        });
        mMediaSession.setActive(true);
        mPlatformVolumeController = new MediaController(this,
                (MediaSession.Token) mMediaSession.getSessionToken().getToken());
        sVolumeService = new WeakReference<>(this);
        Activity volumeActivity = sVolumeActivity.get();
        if (volumeActivity != null && !volumeActivity.isDestroyed()) bindActivityVolume(volumeActivity);
        mSwitchPreferences = getSharedPreferences("switch_audio_output", MODE_PRIVATE);
        mSwitchVolumeListener = (preferences, key) -> updateSwitchVolumeRoute();
        mSwitchPreferences.registerOnSharedPreferenceChangeListener(mSwitchVolumeListener);
        updateSwitchVolumeRoute();

        // Media3 batches callbacks into one event set. Sync once for that set, rather than rebuilding
        // and sending identical metadata/album-art parcels for each callback during an open or seek.
        mSessionSyncListener = new Player.Listener() {
            @Override
            public void onEvents(Player player, Player.Events events) {
                if (events.containsAny(Player.EVENT_PLAYBACK_STATE_CHANGED,
                        Player.EVENT_PLAY_WHEN_READY_CHANGED, Player.EVENT_POSITION_DISCONTINUITY,
                        Player.EVENT_PLAYBACK_PARAMETERS_CHANGED, Player.EVENT_TIMELINE_CHANGED)) {
                    syncSession();
                }
                if (!hasPlaybackIntent() || player.isPlaying()) {
                    mRecoveryTimedOut = false;
                }
                reconcileForeground();
            }
        };
        player.addListener(mSessionSyncListener);
        syncSession();

        mNotificationManager = new PlayerNotificationManager.Builder(
                new NotificationContextWrapper(this), NOTIFICATION_ID, CHANNEL_ID)
                .setChannelNameResourceId(R.string.mobile_playback_channel_name)
                .setChannelDescriptionResourceId(R.string.mobile_playback_channel_desc)
                .setSmallIconResourceId(R.drawable.ic_notification_play)
                .setMediaDescriptionAdapter(new PlayerNotificationManager.MediaDescriptionAdapter() {
                    @Override
                    public CharSequence getCurrentContentTitle(Player player) {
                        Video video = mPresenter != null ? mPresenter.getVideo() : null;
                        return video != null ? Helpers.toString(video.getTitleFull()) : "";
                    }

                    @Nullable
                    @Override
                    public PendingIntent createCurrentContentIntent(Player player) {
                        return contentIntent;
                    }

                    @Nullable
                    @Override
                    public CharSequence getCurrentContentText(Player player) {
                        Video video = mPresenter != null ? mPresenter.getVideo() : null;
                        return video != null ? video.getAuthor() : null;
                    }

                    @Nullable
                    @Override
                    public Bitmap getCurrentLargeIcon(Player player, PlayerNotificationManager.BitmapCallback callback) {
                        return loadArt(callback);
                    }
                })
                .setNotificationListener(new PlayerNotificationManager.NotificationListener() {
                    @Override
                    public void onNotificationPosted(int notificationId, Notification notification, boolean ongoing) {
                        handleNotificationPosted(notificationId, notification, ongoing);
                    }

                    @Override
                    public void onNotificationCancelled(int notificationId, boolean dismissedByUser) {
                        handleNotificationCancelled(dismissedByUser);
                    }
                })
                .build();

        mNotificationManager.setUseNextAction(true);
        mNotificationManager.setUsePreviousAction(true);
        mNotificationManager.setUsePlayPauseActions(true);
        mNotificationManager.setUseStopAction(false);
        // media3 1.5+ dropped the MediaSessionCompat.Token overload; unwrap the platform token
        // (MediaSessionCompat.Token.getToken() returns the framework MediaSession.Token).
        mNotificationManager.setMediaSessionToken(
                (android.media.session.MediaSession.Token) mMediaSession.getSessionToken().getToken());

        // Posts the notification now (if media already loaded) and on every subsequent player event.
        mNotificationManager.setPlayer(mNotificationPlayer);
    }

    void handleNotificationPosted(int notificationId, Notification notification, boolean ongoing) {
        mRestoredForegroundNotification = false;
        if (ongoing && hasPlaybackIntent() && (mIsForeground || mPlayer.getPlaybackState() != Player.STATE_IDLE)
                && (!mRecoveryTimedOut || mPlayer.isPlaying())) {
            if (!mIsForeground) {
                try {
                    startForeground(notificationId, notification);
                    mIsForeground = true;
                } catch (IllegalStateException e) {
                    // Android may deny a first promotion in the background.
                    Log.e(TAG, "startForeground rejected: " + e);
                    return;
                }
            }
            mForegroundNotification = notification;
            reconcileForeground();
        } else if (reconcileForeground()) {
            restoreForegroundNotification();
        }
    }

    void handleNotificationCancelled(boolean dismissedByUser) {
        if (!dismissedByUser && reconcileForeground()) {
            restoreForegroundNotification();
            return;
        }
        dropForeground(ServiceCompat.STOP_FOREGROUND_REMOVE);
        if (dismissedByUser) {
            stopSelf();
        }
    }

    boolean hasActivePlaybackNotification() {
        return mIsForeground;
    }

    private boolean mStartingShortcut;

    // Called while the shortcut activity's player is resumed, before any playlist I/O.
    boolean beginShortcut(PendingIntent content) {
        if (!mIsForeground) {
            Notification loading = new androidx.core.app.NotificationCompat.Builder(this, CHANNEL_ID)
                    .setSmallIcon(R.drawable.ic_notification_play)
                    .setContentTitle(getString(R.string.mobile_pin_loading))
                    .setContentIntent(content).setOngoing(true).build();
            try {
                startForeground(NOTIFICATION_ID, loading);
            } catch (IllegalStateException | SecurityException denied) {
                return false;
            }
            mForegroundNotification = loading;
            mIsForeground = true;
        }
        mStartingShortcut = true;
        armForegroundTimeout();
        return true;
    }

    // Player events still belong to the previous source until the lookup hands off.
    void holdShortcutLookup(Runnable discard) {
        mDiscardShortcutLookup = discard;
    }

    void finishShortcutLookup() {
        mDiscardShortcutLookup = null;
    }

    private void discardShortcutLookup() {
        if (mDiscardShortcutLookup == null) return;
        Runnable discard = mDiscardShortcutLookup;
        mDiscardShortcutLookup = null;
        mStartingShortcut = false;
        discard.run();
    }

    void resumeShortcut() {
        if (!mPlayer.getPlayWhenReady()) {
            mPlayer.play();
            notifyPlayClicked();
        }
        reconcileForeground();
    }

    void cancelShortcut() {
        finishShortcutLookup();
        mStartingShortcut = false;
        if (!hasPlaybackIntent()) abandonPlaybackRecovery();
        else reconcileForeground();
    }

    private boolean hasPlaybackIntent() {
        return mPlayer != null && mPlayer.getPlayWhenReady()
                && mPlayer.getPlaybackState() != Player.STATE_ENDED;
    }

    /** Uses the player snapshot regardless of whether Media3 posts or cancels first. */
    private boolean reconcileForeground() {
        if (!mIsForeground) {
            return false;
        }
        if (mDiscardShortcutLookup != null) return true;
        if (mStartingShortcut && !mReattaching) {
            if (mPlayer == null || !mPlayer.getPlayWhenReady()
                    || mPlayer.getPlaybackState() == Player.STATE_IDLE
                    || mPlayer.getPlaybackState() == Player.STATE_ENDED) return true;
            mStartingShortcut = false;
        }
        if (!mReattaching && !hasPlaybackIntent()) {
            dropForeground(ServiceCompat.STOP_FOREGROUND_DETACH);
            return false;
        }
        if (!mReattaching && mPlayer.isPlaying()) {
            clearForegroundTimeout();
        } else {
            armForegroundTimeout();
        }
        return true;
    }

    private void restoreForegroundNotification() {
        if (mForegroundNotification != null) {
            getSystemService(NotificationManager.class).notify(NOTIFICATION_ID, mForegroundNotification);
            mRestoredForegroundNotification = true;
        }
    }

    private void armForegroundTimeout() {
        if (!mRetainingForeground) {
            mRetainingForeground = true;
            mForegroundHandler.postDelayed(mExpireForeground, FOREGROUND_RECOVERY_LIMIT_MS);
        }
    }

    private void clearForegroundTimeout() {
        mForegroundHandler.removeCallbacks(mExpireForeground);
        mRetainingForeground = false;
    }

    void stopPlayback() {
        if (mPlayer != null) {
            mPlayer.pause();
            mPlayer.stop();
        }
        abandonPlaybackRecovery();
    }

    void abandonPlaybackRecovery() {
        dropForeground(ServiceCompat.STOP_FOREGROUND_REMOVE);
    }

    private void dropForeground(int flags) {
        discardShortcutLookup();
        mStartingShortcut = false;
        clearForegroundTimeout();
        mForegroundNotification = null;
        if (mRestoredForegroundNotification) {
            getSystemService(NotificationManager.class).cancel(NOTIFICATION_ID);
            mRestoredForegroundNotification = false;
        }
        if (mIsForeground) {
            ServiceCompat.stopForeground(this, flags);
            mIsForeground = false;
        }
    }

    /** Detach before releasing the engine while keeping an existing active session foreground. */
    void detachForReplacement() {
        mReattaching = hasPlaybackIntent();
        if (mReattaching && mIsForeground) {
            armForegroundTimeout();
        }
        try {
            releaseInternal(false);
        } finally {
            mReattaching = false;
        }
    }

    /** Detach + tear down media session and notification. Called before the player is released. */
    public void detachPlayer() {
        releaseInternal(true);
    }

    /**
     * Foreground-recovery hook (called from the Activity's onResume): if a background
     * {@code startForeground} was rejected (see {@code onNotificationPosted}), re-post the current
     * notification now that the app is in the foreground - the promotion is retried and succeeds.
     */
    public void ensureForeground() {
        if (!mIsForeground && mNotificationManager != null) {
            mNotificationManager.invalidate();
        }
    }

    private void releaseInternal(boolean removeNotification) {
        if (removeNotification) {
            abandonPlaybackRecovery();
            mRecoveryTimedOut = false;
        }
        if (sVolumeService.get() == this) {
            sVolumeService.clear();
            Activity activity = sVolumeActivity.get();
            if (activity != null && !activity.isDestroyed()) activity.setMediaController(null);
        }
        mPlatformVolumeController = null;
        if (mSwitchPreferences != null && mSwitchVolumeListener != null) {
            mSwitchPreferences.unregisterOnSharedPreferenceChangeListener(mSwitchVolumeListener);
            mSwitchVolumeListener = null;
        }
        mSwitchVolumeProvider = null;
        if (mNotificationManager != null) {
            mNotificationManager.setPlayer(null); // triggers onNotificationCancelled -> stopForeground
            mNotificationManager = null;
        }
        if (mPlayer != null && mSessionSyncListener != null) {
            mPlayer.removeListener(mSessionSyncListener);
        }
        mSessionSyncListener = null;
        if (mMediaSession != null) {
            mMediaSession.setActive(false);
            mMediaSession.release();
            mMediaSession = null;
        }
        if (removeNotification) {
            stopSelf();
        }
        // Invalidate callbacks before cancelling their requests.
        mArtwork.clear();
        // Release the Glide target so the loaded bitmap + its request can be collected.
        if (mArtTarget != null) {
            try {
                Glide.with(getApplicationContext()).clear(mArtTarget);
            } catch (Exception e) {
                // ignore
            }
            mArtTarget = null;
        }
        mPresenter = null;
        mPlayer = null;
        mNotificationPlayer = null;
    }

    /** Remote media volume also works while the app is backgrounded or the screen is locked. */
    private void updateSwitchVolumeRoute() {
        if (mMediaSession == null) return;
        com.newtube.mobile.audio.SwitchAudioOutput output = com.newtube.mobile.audio.SwitchAudioOutput.get(this);
        if (!output.isSelected()) {
            if (mSwitchVolumeProvider != null) {
                mSwitchVolumeProvider = null;
                mMediaSession.setPlaybackToLocal(android.media.AudioManager.STREAM_MUSIC);
            }
            Activity activity = sVolumeActivity.get();
            if (activity != null && !activity.isDestroyed()) bindActivityVolume(activity);
            return;
        }
        int volume = com.newtube.mobile.audio.SwitchAudioOutput.getSavedVolume(this);
        if (mSwitchVolumeProvider == null) {
            mSwitchVolumeProvider = new androidx.media.VolumeProviderCompat(
                    androidx.media.VolumeProviderCompat.VOLUME_CONTROL_ABSOLUTE, 100, volume) {
                @Override public void onSetVolumeTo(int value) { setSwitchVolume(value); }
                @Override public void onAdjustVolume(int direction) {
                    setSwitchVolume(com.newtube.mobile.audio.SwitchAudioOutput.getSavedVolume(
                            MobilePlaybackService.this) + direction * 5);
                }
            };
            mMediaSession.setPlaybackToRemote(mSwitchVolumeProvider);
            Activity activity = sVolumeActivity.get();
            if (activity != null && !activity.isDestroyed()) bindActivityVolume(activity);
        } else {
            mSwitchVolumeProvider.setCurrentVolume(volume);
        }
    }

    private void setSwitchVolume(int value) {
        restartSleepTimer();
        int bounded = Math.max(0, Math.min(100, value));
        SwitchAudioOutput.get(this).setVolume(bounded);
        if (mSwitchVolumeProvider != null) mSwitchVolumeProvider.setCurrentVolume(bounded);
    }

    @Override
    public void onDestroy() {
        releaseInternal(true);
        super.onDestroy();
    }

    /** Push the current player state + metadata into the (lock-screen) media session. */
    private void syncSession() {
        if (mMediaSession == null || mPlayer == null) {
            return;
        }

        int sessionState;
        switch (mPlayer.getPlaybackState()) {
            case Player.STATE_BUFFERING:
                sessionState = mPlayer.getPlayWhenReady()
                        ? PlaybackStateCompat.STATE_BUFFERING : PlaybackStateCompat.STATE_PAUSED;
                break;
            case Player.STATE_READY:
                sessionState = mPlayer.getPlayWhenReady()
                        ? PlaybackStateCompat.STATE_PLAYING : PlaybackStateCompat.STATE_PAUSED;
                break;
            case Player.STATE_ENDED:
                sessionState = PlaybackStateCompat.STATE_STOPPED;
                break;
            case Player.STATE_IDLE:
            default:
                sessionState = mIsForeground && hasPlaybackIntent()
                        ? PlaybackStateCompat.STATE_BUFFERING : PlaybackStateCompat.STATE_NONE;
                break;
        }

        mMediaSession.setPlaybackState(new PlaybackStateCompat.Builder()
                .setActions(SESSION_ACTIONS)
                .setState(sessionState, mPlayer.getCurrentPosition(), mPlayer.getPlaybackParameters().speed)
                .setBufferedPosition(mPlayer.getBufferedPosition())
                .build());
        mMediaSession.setMetadata(buildMetadata());
    }

    private MediaMetadataCompat buildMetadata() {
        Video video = mPresenter != null ? mPresenter.getVideo() : null;
        if (video == null) {
            return null;
        }

        MediaMetadataCompat.Builder builder = new MediaMetadataCompat.Builder();
        builder.putString(MediaMetadataCompat.METADATA_KEY_TITLE, video.getTitleFull());
        builder.putString(MediaMetadataCompat.METADATA_KEY_DISPLAY_TITLE, video.getTitleFull());
        builder.putString(MediaMetadataCompat.METADATA_KEY_ARTIST, video.getAuthor());
        builder.putString(MediaMetadataCompat.METADATA_KEY_DISPLAY_SUBTITLE,
                Helpers.toString(video.getSecondTitleFull()));
        builder.putString(MediaMetadataCompat.METADATA_KEY_ALBUM_ART_URI, video.getCardImageUrl());
        Bitmap art = mArtwork.get(artworkUrl(video));
        if (art != null) {
            builder.putBitmap(MediaMetadataCompat.METADATA_KEY_ALBUM_ART, art);
        }
        // Duration for the lock-screen / media-control scrubber. The player returns C.TIME_UNSET
        // (negative) until the timeline is known, so only publish a real positive duration.
        long durationMs = mPlayer != null ? mPlayer.getDuration() : 0;
        if (durationMs > 0) {
            builder.putLong(MediaMetadataCompat.METADATA_KEY_DURATION, durationMs);
        }
        return builder.build();
    }

    /** Load the current video thumbnail as the notification/lock-screen large icon (async, cached). */
    @Nullable
    private Bitmap loadArt(PlayerNotificationManager.BitmapCallback callback) {
        Video video = mPresenter != null ? mPresenter.getVideo() : null;
        String url = artworkUrl(video);

        if (TextUtils.isEmpty(url)) {
            mArtwork.clear();
            if (mArtTarget != null) {
                Glide.with(getApplicationContext()).clear(mArtTarget);
                mArtTarget = null;
            }
            return null;
        }

        // Serve the cached bitmap synchronously for the same video.
        Bitmap art = mArtwork.get(url);
        if (art != null) {
            return art;
        }

        // Each notification update supplies a new callback (older ones can be ignored by Media3).
        // Keep the latest callback while the same URL is loading instead of restarting its request.
        final long request = mArtwork.request(url, callback::onBitmap);
        if (request == 0) {
            return null;
        }

        // Cancel any in-flight art load before starting a new one (avoids leaking the target).
        if (mArtTarget != null) {
            Glide.with(getApplicationContext()).clear(mArtTarget);
            mArtTarget = null;
        }

        // Bounded target size + .override() so Glide decodes a downscaled bitmap, not SIZE_ORIGINAL.
        mArtTarget = new CustomTarget<Bitmap>(ART_SIZE_PX, ART_SIZE_PX) {
            @Override
            public void onResourceReady(Bitmap resource, @Nullable Transition<? super Bitmap> transition) {
                Video selectedVideo = mPresenter != null ? mPresenter.getVideo() : null;
                if (mArtwork.complete(request, artworkUrl(selectedVideo), resource)) {
                    // Artwork can arrive after the last player event. Publish it to the lock screen
                    // now, with the same video identity check used by the notification cache.
                    if (mMediaSession != null) {
                        mMediaSession.setMetadata(buildMetadata());
                    }
                }
            }

            @Override
            public void onLoadFailed(@Nullable android.graphics.drawable.Drawable errorDrawable) {
                mArtwork.fail(request);
            }

            @Override
            public void onLoadCleared(@Nullable android.graphics.drawable.Drawable placeholder) {
                // no-op
            }
        };

        Glide.with(getApplicationContext())
                .asBitmap()
                .load(url)
                .override(ART_SIZE_PX, ART_SIZE_PX)
                .into(mArtTarget);

        return null;
    }

    private static String artworkUrl(Video video) {
        return ClickbaitRemover.fitThumbnail(video != null ? video.getCardImageUrl() : null,
                ART_SIZE_PX);
    }
}
