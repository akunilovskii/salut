package com.newtube.mobile.ui.browse;

import android.view.View;

import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;

/** Positions the native Browse spinner in the part of the feed below the visible header. */
final class BrowseRefreshIndicator {
    private final SwipeRefreshLayout mSwipe;
    private final View mSpinner;
    private final View mToolbarFrame;
    private final View mToolbar;
    private final View mStatusScrim;

    BrowseRefreshIndicator(SwipeRefreshLayout swipe, View content, View toolbarFrame,
            View toolbar, View statusScrim) {
        mSwipe = swipe;
        // SwipeRefreshLayout adds its own indicator alongside the single XML content child.
        mSpinner = swipe.getChildAt(swipe.getChildAt(0) == content ? 1 : 0);
        mToolbarFrame = toolbarFrame;
        mToolbar = toolbar;
        mStatusScrim = statusScrim;

        int gap = Math.round(12 * swipe.getResources().getDisplayMetrics().density);
        // Start half a circle above the resting position. Native scaling keeps the
        // visible circle below the header even at the beginning of a short pull.
        swipe.setProgressViewOffset(true, gap - swipe.getProgressCircleDiameter() / 2, gap);

        View.OnLayoutChangeListener update = (view, left, top, right, bottom,
                oldLeft, oldTop, oldRight, oldBottom) -> updateAnchor();
        swipe.addOnLayoutChangeListener(update);
        toolbarFrame.addOnLayoutChangeListener(update);
        toolbar.addOnLayoutChangeListener(update);
        statusScrim.addOnLayoutChangeListener(update);
        updateAnchor();
    }

    void updateAnchor() {
        float toolbarBottom = mToolbarFrame.getTop() + mToolbar.getY() + mToolbar.getHeight();
        float headerBottom = Math.max(mStatusScrim.getBottom(), toolbarBottom);
        // Changing the native start/end offsets here would reset an in-flight pull or refresh.
        mSpinner.setTranslationY(headerBottom - mSwipe.getTop());
    }
}
