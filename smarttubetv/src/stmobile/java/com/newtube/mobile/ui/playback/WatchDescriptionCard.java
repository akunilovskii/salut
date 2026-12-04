package com.newtube.mobile.ui.playback;

import android.content.Context;
import android.util.AttributeSet;
import android.widget.LinearLayout;

import java.util.function.IntConsumer;

/** Resolves the preview and disclosure visibility before measuring the card's children. */
public final class WatchDescriptionCard extends LinearLayout {
    private IntConsumer mMeasureContentWidth;

    public WatchDescriptionCard(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    void setOnMeasureContentWidth(IntConsumer listener) {
        mMeasureContentWidth = listener;
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        if (mMeasureContentWidth != null && MeasureSpec.getMode(widthMeasureSpec) != MeasureSpec.UNSPECIFIED) {
            int width = MeasureSpec.getSize(widthMeasureSpec) - getPaddingLeft() - getPaddingRight();
            mMeasureContentWidth.accept(Math.max(0, width));
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
    }
}
