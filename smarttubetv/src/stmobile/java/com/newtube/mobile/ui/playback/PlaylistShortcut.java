package com.newtube.mobile.ui.playback;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.text.TextUtils;
import android.view.View;
import android.widget.Toast;

import androidx.core.content.pm.ShortcutInfoCompat;
import androidx.core.content.pm.ShortcutManagerCompat;
import androidx.core.graphics.drawable.IconCompat;

import com.bumptech.glide.Glide;
import com.bumptech.glide.request.target.CustomTarget;
import com.bumptech.glide.request.transition.Transition;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.misc.MediaServiceManager;
import com.liskovsoft.smartyoutubetv2.tv.R;
import com.newtube.mobile.subscriptions.SubscriptionSeenStore;

import java.util.UUID;

/** Only an opaque, locally registered handle leaves the app. Progress also exists before pinning. */
public final class PlaylistShortcut {
    static final String ACTION = "com.newtube.mobile.PLAY_PLAYLIST_AUDIO";
    final String account;
    final String playlist;
    private final String key;

    PlaylistShortcut(String account, String playlist) {
        this.account = account;
        this.playlist = playlist;
        key = account + "/" + playlist;
    }

    static String currentAccount() {
        var account = MediaServiceManager.instance().getSelectedAccount();
        return account == null || account.isEmpty() ? null : account.getId() + "/" + SubscriptionSeenStore.accountKey(account);
    }

    static SharedPreferences store(Context context) {
        return context.getSharedPreferences("playlist_shortcuts", Context.MODE_PRIVATE);
    }

    String register(SharedPreferences prefs, String title) {
        String id = prefs.getString("id/" + key, null);
        if (id == null) id = UUID.randomUUID().toString();
        prefs.edit().putString("id/" + key, id).putString("list/" + id, playlist)
                .putString("title/" + id, title).apply();
        return id;
    }

    static PlaylistShortcut lookup(SharedPreferences prefs, String id, String account) {
        if (account == null || id == null) return null;
        String list = prefs.getString("list/" + id, null);
        if (TextUtils.isEmpty(list)) return null;
        PlaylistShortcut source = new PlaylistShortcut(account, list);
        return id.equals(prefs.getString("id/" + source.key, null)) ? source : null;
    }

    boolean isCurrent(SharedPreferences prefs, String id) {
        PlaylistShortcut current = lookup(prefs, id, currentAccount());
        return current != null && playlist.equals(current.playlist) && account.equals(current.account);
    }

    static int lookupError(SharedPreferences prefs, String id) {
        String list = prefs.getString("list/" + id, null);
        String account = currentAccount();
        if (!TextUtils.isEmpty(list) && account != null && lookup(prefs, id, account) == null) {
            // Only prompt for another account if the original reverse binding still exists.
            for (var entry : prefs.getAll().entrySet()) {
                if (entry.getKey().startsWith("id/") && entry.getKey().endsWith("/" + list)
                        && id.equals(entry.getValue())) return R.string.mobile_pin_account;
            }
        }
        return R.string.mobile_pin_error;
    }

    void save(SharedPreferences prefs, String video, long position, long duration) {
        if (TextUtils.isEmpty(video) || position < 0 || duration <= 0) return;
        prefs.edit().putString("video/" + key, video)
                .putLong("position/" + key, duration - position < 3000 ? 0 : position).apply();
    }

    String video(SharedPreferences prefs) { return prefs.getString("video/" + key, null); }
    long position(SharedPreferences prefs) { return prefs.getLong("position/" + key, 0); }

    public static void bind(View button, Video card, String cover) {
        String list = "VLWL".equals(card.channelId) ? "WL" : card.getPlaylistId();
        Context context = button.getContext();
        boolean supported = Build.VERSION.SDK_INT >= 26 && !TextUtils.isEmpty(list)
                && !TextUtils.isEmpty(card.getTitle()) && ShortcutManagerCompat.isRequestPinShortcutSupported(context);
        button.setVisibility(supported ? View.VISIBLE : View.GONE);
        if (!supported) {
            button.setOnClickListener(null);
            return;
        }
        String owner = currentAccount();
        button.setOnClickListener(view -> {
            if (owner == null || !owner.equals(currentAccount())) {
                feedback(context, R.string.mobile_pin_account);
                return;
            }
            PlaylistShortcut source = new PlaylistShortcut(owner, list);
            Glide.with(view).asBitmap().load(cover).centerCrop().into(new CustomTarget<Bitmap>(192, 192) {
                @Override public void onResourceReady(Bitmap image, Transition<? super Bitmap> transition) {
                    pin(IconCompat.createWithBitmap(image.copy(Bitmap.Config.ARGB_8888, false)));
                }
                @Override public void onLoadFailed(Drawable error) {
                    pin(IconCompat.createWithResource(context, context.getApplicationInfo().icon));
                }
                @Override public void onLoadCleared(Drawable placeholder) { }

                private void pin(IconCompat icon) {
                    if (!view.isAttachedToWindow()) return;
                    if (!owner.equals(currentAccount())) {
                        feedback(context, R.string.mobile_pin_account);
                        return;
                    }
                    String id = source.register(store(context), card.getTitle());
                    ShortcutInfoCompat shortcut = new ShortcutInfoCompat.Builder(context, id)
                            .setShortLabel(card.getTitle()).setIcon(icon)
                            .setIntent(intent(context, id)).build();
                    try {
                        if (ShortcutManagerCompat.requestPinShortcut(context, shortcut, null)) return;
                    } catch (IllegalStateException | SecurityException ignored) {
                        // The launcher or lock state can change during the image request.
                    }
                    feedback(context, R.string.mobile_pin_failed);
                }
            });
        });
    }

    static Intent intent(Context context, String id) {
        return new Intent(context, PlaylistShortcutActivity.class).setAction(ACTION).putExtra("id", id);
    }

    static void feedback(Context context, int message) {
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show();
    }
}
