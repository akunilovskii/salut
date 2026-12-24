package com.newtube.mobile.ui.browse;

import android.animation.ObjectAnimator;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.liskovsoft.smartyoutubetv2.tv.R;

/** A clipped title viewport above the fixed channel and views lines. */
final class ChannelHomeTitle extends FrameLayout {
    private ObjectAnimator motion;

    static void install(View row) {
        TextView title = row.findViewById(R.id.related_title);
        LinearLayout details = (LinearLayout) title.getParent();
        details.getLayoutParams().height = row.getResources()
                .getDimensionPixelSize(R.dimen.mobile_watch_related_thumb_height);
        for (int id : new int[]{R.id.related_channel, R.id.related_subtitle}) {
            TextView line = row.findViewById(id);
            line.setMaxLines(1);
            line.setEllipsize(TextUtils.TruncateAt.END);
        }
        details.removeView(title);
        title.setEllipsize(null);
        title.setMaxLines(Integer.MAX_VALUE);
        ChannelHomeTitle viewport = new ChannelHomeTitle(title);
        details.addView(viewport, 0, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1));
    }

    private ChannelHomeTitle(TextView title) {
        super(title.getContext());
        addView(title, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.TOP));
    }

    @Override protected void onMeasure(int width, int height) {
        super.onMeasure(width, height);
        // Let the text wrap to its full height, even when only a few lines fit.
        getChildAt(0).measure(MeasureSpec.makeMeasureSpec(getMeasuredWidth(), MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
    }

    @Override protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        super.onLayout(changed, left, top, right, bottom);
        updateMotion();
    }

    private void updateMotion() {
        View title = getChildAt(0);
        int overflow = title.getHeight() - getHeight();
        if (motion != null) motion.cancel();
        motion = null;
        title.setTranslationY(0);
        if (!isAttachedToWindow() || overflow <= 0 || getHeight() == 0) return;

        motion = ObjectAnimator.ofFloat(title, View.TRANSLATION_Y, 0, -overflow);
        motion.setDuration(Math.max(2500L, Math.round(100f * overflow / getResources().getDisplayMetrics().density)));
        motion.setStartDelay(1200);
        motion.setRepeatMode(ObjectAnimator.REVERSE);
        motion.setRepeatCount(ObjectAnimator.INFINITE);
        motion.start();
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        updateMotion();
    }

    @Override protected void onDetachedFromWindow() {
        if (motion != null) motion.cancel();
        motion = null;
        super.onDetachedFromWindow();
    }
}
