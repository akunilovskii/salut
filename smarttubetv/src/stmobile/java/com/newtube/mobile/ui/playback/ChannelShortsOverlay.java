package com.newtube.mobile.ui.playback;

import android.graphics.Color;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.manager.PlayerConstants;
import android.view.*;
import android.widget.*;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.tv.R;
import java.util.List;
import java.util.function.Consumer;

/** Gesture surface on the existing player, only for the explicit channel Shorts handoff. */
final class ChannelShortsOverlay extends FrameLayout {
    static boolean localFullscreen(boolean comments, boolean casting, boolean pip) {
        return !comments && !casting && !pip;
    }

    static int resizeMode(boolean localFullscreen, boolean vertical) {
        // Media3 ZOOM scales both axes equally and clips the centered excess.
        return localFullscreen && vertical ? PlayerConstants.RESIZE_MODE_FIT_BOTH
                : PlayerConstants.RESIZE_MODE_DEFAULT;
    }

    private final TextView caption;
    private final ImageButton comments;
    // Video holds its group weakly. Keep the loop identity alive for the whole session.
    private final SourcePlaybackLaunch.Snapshot source;
    private final List<Video> videos;
    private int current;

    ChannelShortsOverlay(MobilePlaybackActivity host, SourcePlaybackLaunch.Snapshot source, Consumer<Video> play,
                         Runnable pause, Runnable back, View like, View dislike, View share, View save, Runnable discussion) {
        super(host);
        this.source = source;
        this.videos = source.videos;
        setClickable(true);
        setOnClickListener(v -> pause.run());
        setOnTouchListener(new OnTouchListener() {
            private float startX, startY;
            @Override public boolean onTouch(View view, MotionEvent event) {
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        startX = event.getX();
                        startY = event.getY();
                        break;
                    case MotionEvent.ACTION_UP:
                        float dx = Math.abs(event.getX() - startX);
                        float dy = event.getY() - startY;
                        if (Math.abs(dy) > Math.max(dx, dp(48))) {
                            int target = current + (dy < 0 ? 1 : -1);
                            if (target >= 0 && target < videos.size()) play.accept(videos.get(target));
                        } else if (Math.max(dx, Math.abs(dy)) <= ViewConfiguration.get(host).getScaledTouchSlop()) {
                            performClick();
                        }
                        break;
                }
                return true;
            }
        });
        caption = new TextView(host);
        caption.setTextColor(Color.WHITE);
        caption.setShadowLayer(5, 0, 2, Color.BLACK);
        caption.setTextSize(16);
        caption.setMaxLines(4);
        LayoutParams title = new LayoutParams(-1, -2, Gravity.BOTTOM);
        title.setMargins(dp(16), 0, dp(72), dp(52));
        addView(caption, title);
        LinearLayout rail = new LinearLayout(host);
        rail.setOrientation(LinearLayout.VERTICAL);
        rail.addView(button(R.drawable.ic_watch_thumb_up_outline, R.string.mobile_watch_like, like::performClick));
        rail.addView(button(R.drawable.ic_watch_thumb_down_outline, R.string.mobile_watch_dislike, dislike::performClick));
        rail.addView(button(R.drawable.ic_watch_share, R.string.mobile_watch_share, share::performClick));
        comments = button(R.drawable.ic_watch_comment, R.string.posts_comments, discussion);
        comments.setVisibility(GONE);
        rail.addView(comments);
        rail.addView(button(R.drawable.ic_player_playlist_add, R.string.mobile_watch_save, save::performClick));
        LayoutParams actions = new LayoutParams(-2, -2, Gravity.END | Gravity.BOTTOM);
        actions.setMargins(0, 0, dp(8), dp(92));
        addView(rail, actions);
        LayoutParams close = new LayoutParams(dp(48), dp(48), Gravity.TOP | Gravity.START);
        close.topMargin = dp(36);
        addView(button(R.drawable.ic_mobile_back_arrow, R.string.channel_dismiss, back), close);
    }

    void commentsAvailable(boolean available) {
        comments.setVisibility(available ? VISIBLE : GONE);
    }

    boolean bind(Video video) {
        if (video == null) return false;
        for (int i = 0; i < videos.size(); i++) {
            Video candidate = videos.get(i);
            if (!candidate.videoId.equals(video.videoId)) continue;
            current = i;
            video.isShorts = true;
            video.setGroup(source.group);
            String name = video.author != null ? video.author : candidate.author;
            String title = video.title != null ? video.title : candidate.title;
            caption.setText((name != null ? name + "\n" : "") + (title != null ? title : ""));
            return true;
        }
        return false;
    }

    private int dp(int n) { return Math.round(n * getResources().getDisplayMetrics().density); }

    private ImageButton button(int icon, int label, Runnable click) {
        ImageButton button = new ImageButton(getContext());
        button.setImageResource(icon);
        button.setColorFilter(Color.WHITE);
        button.setBackgroundColor(0x44000000);
        button.setContentDescription(getResources().getString(label));
        button.setLayoutParams(new LinearLayout.LayoutParams(dp(48), dp(56)));
        button.setOnClickListener(v -> click.run());
        return button;
    }
}
