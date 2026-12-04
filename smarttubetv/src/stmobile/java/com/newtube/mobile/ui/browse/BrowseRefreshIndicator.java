package com.newtube.mobile.ui.browse;

import android.view.View;

import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;

import java.util.function.Consumer;

/** Anchors the native Browse spinner and associates each pull with its reload. */
final class BrowseRefreshIndicator {
    private final SwipeRefreshLayout mSwipe;
    private final View mSpinner;
    private final View mToolbarFrame;
    private final View mToolbar;
    private final View mStatusScrim;
    private Runnable mPullCompletion;
    private boolean mTapFeedback;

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
        // AndroidX uses this for both its drag travel and overshoot resistance. The release
        // still targets the 12 dp end offset and keeps the original refresh threshold.
        swipe.setSlingshotDistance(Math.round(44 * swipe.getResources().getDisplayMetrics().density));

        View.OnLayoutChangeListener update = (view, left, top, right, bottom,
                oldLeft, oldTop, oldRight, oldBottom) -> updateAnchor();
        swipe.addOnLayoutChangeListener(update);
        toolbarFrame.addOnLayoutChangeListener(update);
        toolbar.addOnLayoutChangeListener(update);
        statusScrim.addOnLayoutChangeListener(update);
        updateAnchor();
    }

    void bindRefresh(Consumer<Runnable> reload) {
        mSwipe.setOnRefreshListener(() -> {
            Runnable completion = new Runnable() {
                @Override
                public void run() {
                    // Native refresh starts in the settle animation's end callback. Let that
                    // animation finish dispatching before resetting a synchronous result.
                    mSwipe.post(() -> {
                        if (mPullCompletion == this) {
                            clear();
                        }
                    });
                }
            };
            mPullCompletion = completion;
            reload.accept(completion);
        });
    }

    void showTapFeedback() {
        if (!mSwipe.isRefreshing()) {
            mTapFeedback = true;
            mSwipe.setRefreshing(true);
        }
    }

    void clearTapFeedback() {
        if (mTapFeedback) {
            mTapFeedback = false;
            mSwipe.setRefreshing(false);
        }
    }

    void clear() {
        mPullCompletion = null;
        mTapFeedback = false;
        // A completed pull must be visually idle even if an animation-end callback is lost.
        // Reapplying the same offsets invokes AndroidX's native reset and preserves the anchor.
        mSwipe.setProgressViewOffset(true, mSwipe.getProgressViewStartOffset(),
                mSwipe.getProgressViewEndOffset());
    }

    void updateAnchor() {
        float toolbarBottom = mToolbarFrame.getTop() + mToolbar.getY() + mToolbar.getHeight();
        float headerBottom = Math.max(mStatusScrim.getBottom(), toolbarBottom);
        // Changing the native start/end offsets here would reset an in-flight pull or refresh.
        mSpinner.setTranslationY(headerBottom - mSwipe.getTop());
    }
}
