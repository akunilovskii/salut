package com.newtube.mobile.ui.playback;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.app.Notification;
import android.os.Looper;

import androidx.media3.common.Player;
import androidx.media3.exoplayer.ExoPlayer;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;

import java.lang.reflect.Proxy;
import java.time.Duration;

import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, manifest = Config.NONE, application = Application.class)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class MobilePlaybackServiceTest {
    private static final int NOTIFICATION_ID = 41337;
    private MobilePlaybackService service;
    private int state = Player.STATE_READY;
    private boolean playWhenReady = true;
    private final Notification notification = new Notification();

    @Before
    public void setUp() throws Exception {
        service = Robolectric.buildService(MobilePlaybackService.class).create().get();
        ExoPlayer player = (ExoPlayer) Proxy.newProxyInstance(ExoPlayer.class.getClassLoader(),
                new Class<?>[] {ExoPlayer.class}, (instance, method, args) -> {
                    switch (method.getName()) {
                        case "getPlaybackState": return state;
                        case "getPlayWhenReady": return playWhenReady;
                        case "isPlaying": return state == Player.STATE_READY && playWhenReady;
                        case "play": playWhenReady = true; return null;
                        case "pause": playWhenReady = false; return null;
                        case "stop": state = Player.STATE_IDLE; return null;
                        default: throw new AssertionError(method.getName());
                    }
                });
        var playerField = MobilePlaybackService.class.getDeclaredField("mPlayer");
        playerField.setAccessible(true);
        playerField.set(service, player);
    }

    @Test
    public void sourceReplacementRetainsForegroundAcrossBothNotificationOrders() {
        post(true);
        assertTrue(service.hasActivePlaybackNotification());

        state = Player.STATE_IDLE;
        service.handleNotificationCancelled(false);
        post(false);
        assertTrue(service.hasActivePlaybackNotification());
        state = Player.STATE_BUFFERING;
        post(true);
        assertTrue(service.hasActivePlaybackNotification());
        state = Player.STATE_READY;
        post(false);
        assertTrue(service.hasActivePlaybackNotification());
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(
                MobilePlaybackService.FOREGROUND_RECOVERY_LIMIT_MS));
        assertTrue(service.hasActivePlaybackNotification());
    }

    @Test
    public void repeatedIdleAndBufferingCannotExtendForegroundIndefinitely() {
        post(true);
        state = Player.STATE_IDLE;
        post(false);
        long limit = MobilePlaybackService.FOREGROUND_RECOVERY_LIMIT_MS;
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(limit - 1));
        state = Player.STATE_BUFFERING;
        post(true);
        assertTrue(service.hasActivePlaybackNotification());
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(1));
        post(true);
        assertFalse(service.hasActivePlaybackNotification());
    }

    @Test
    public void pauseEndStopAndTerminalFailureEachReleaseForeground() {
        post(true);
        state = Player.STATE_BUFFERING;
        playWhenReady = false;
        post(false);
        assertFalse(service.hasActivePlaybackNotification());

        playWhenReady = true;
        state = Player.STATE_READY;
        post(true);
        state = Player.STATE_ENDED;
        post(false);
        assertFalse(service.hasActivePlaybackNotification());

        state = Player.STATE_READY;
        post(true);
        service.stopPlayback();
        assertFalse(playWhenReady);
        assertFalse(service.hasActivePlaybackNotification());

        playWhenReady = true;
        state = Player.STATE_READY;
        post(true);
        state = Player.STATE_IDLE;
        post(false);
        service.abandonPlaybackRecovery();
        assertFalse(service.hasActivePlaybackNotification());
        post(false);
        assertFalse(service.hasActivePlaybackNotification());
    }

    @Test
    public void idleNotificationCannotAcquireForeground() {
        state = Player.STATE_IDLE;
        post(true);
        service.handleNotificationCancelled(false);
        assertFalse(service.hasActivePlaybackNotification());
    }

    @Test public void repeatShortcutResumesOnlyWhenPausedAndClearsStartupTimeout() {
        post(true);
        assertTrue(service.beginShortcut(null));
        service.resumeShortcut();
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(
                MobilePlaybackService.FOREGROUND_RECOVERY_LIMIT_MS));
        assertTrue(service.hasActivePlaybackNotification());
        playWhenReady = false;
        post(false);
        assertTrue(service.beginShortcut(null));
        service.resumeShortcut();
        assertTrue(playWhenReady);
        assertTrue(service.hasActivePlaybackNotification());
    }

    @Test public void oldSourceCannotConsumeTheLookupGrantBeforeHandoff() {
        post(true);
        assertTrue(service.beginShortcut(null));
        service.holdShortcutLookup(() -> { throw new AssertionError("lost lookup"); });
        post(true); // A is still playing.
        state = Player.STATE_ENDED;
        service.handleNotificationCancelled(false);
        assertTrue(service.hasActivePlaybackNotification());
        state = Player.STATE_READY;
        post(true); // A advanced to the next item.
        playWhenReady = false;
        post(false);
        assertTrue(service.hasActivePlaybackNotification());
        service.finishShortcutLookup();
        state = Player.STATE_BUFFERING;
        playWhenReady = true;
        post(true);
        playWhenReady = false;
        post(false);
        assertFalse(service.hasActivePlaybackNotification());
    }

    @Test public void lookupExpiryDiscardsLateResultWithoutStoppingOldPlayback() {
        post(true);
        boolean[] cancelled = {false};
        assertTrue(service.beginShortcut(null));
        service.holdShortcutLookup(() -> cancelled[0] = true);
        post(true);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(
                MobilePlaybackService.FOREGROUND_RECOVERY_LIMIT_MS));
        assertTrue(cancelled[0]);
        assertTrue(service.hasActivePlaybackNotification());
        playWhenReady = false;
        post(false);
        assertFalse(service.hasActivePlaybackNotification());
    }

    private void post(boolean ongoing) {
        service.handleNotificationPosted(NOTIFICATION_ID, notification, ongoing);
    }
}
