package com.newtube.mobile.ui.browse;

import android.app.Activity;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.util.TypedValue;
import android.view.View;
import android.widget.TextView;

import androidx.core.widget.TextViewCompat;

import com.liskovsoft.smartyoutubetv2.tv.R;

/**
 * NEWTUBE(you-subscreen): Browse's top bar. On a root destination it is the "Salut" wordmark; a
 * section opened from a You row (Sports, Playlists, ...) is a sub-screen of You, so it gets a back
 * arrow and the section's name - like YouTube's You sub-pages - instead of a wordmark that gave
 * no hint where the user was or that back returns to You.
 */
final class BrowseTopBar {
    private static final float SUBSCREEN_TITLE_SP = 20f;

    private final TextView mTitle;
    private final View mBack;
    private final int mWordmarkInset;
    private final int mBesideBackInset;
    private final Drawable mWordmark;

    BrowseTopBar(Activity activity, Runnable onBack) {
        mTitle = activity.findViewById(R.id.mobile_title_bar);
        mBack = activity.findViewById(R.id.mobile_title_back);
        mBack.setOnClickListener(v -> onBack.run());
        mWordmarkInset = mTitle.getPaddingStart();
        mBesideBackInset = activity.getResources()
                .getDimensionPixelSize(R.dimen.mobile_dialog_title_inset_with_back);
        mWordmark = activity.getDrawable(R.drawable.ic_salut_toolbar_logo);
        mTitle.addOnLayoutChangeListener((view, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
            if (mBack.getVisibility() != View.VISIBLE && right - left != oldRight - oldLeft) {
                showWordmark();
            }
        });
    }

    private void showWordmark() {
        int available = mTitle.getWidth() - mTitle.getPaddingStart() - mTitle.getPaddingEnd();
        int width = Math.min(mWordmark.getIntrinsicWidth(), Math.max(0, available));
        int height = Math.round(width * (float) mWordmark.getIntrinsicHeight() / mWordmark.getIntrinsicWidth());
        mWordmark.setBounds(0, 0, width, height);
        mTitle.setCompoundDrawablesRelative(mWordmark, null, null, null);
    }

    /**
     * A tab shows the wordmark; a sub-screen shows the back arrow and {@code title} (the wordmark
     * text if the section came without one - the arrow is what matters).
     */
    void show(boolean subScreen, CharSequence title) {
        mBack.setVisibility(subScreen ? View.VISIBLE : View.GONE);
        if (subScreen) {
            mTitle.setCompoundDrawablesRelative(null, null, null, null);
        }
        mTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        mTitle.setTextScaleX(1f);
        mTitle.setLetterSpacing(0f);
        mTitle.setText(subScreen && title != null && title.length() > 0
                ? title : "");
        if (subScreen) {
            TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(mTitle, 14,
                    (int) SUBSCREEN_TITLE_SP, 1, TypedValue.COMPLEX_UNIT_SP);
        }
        mTitle.setPaddingRelative(subScreen ? mBesideBackInset : mWordmarkInset,
                mTitle.getPaddingTop(), mTitle.getPaddingEnd(), mTitle.getPaddingBottom());
        if (!subScreen) {
            showWordmark();
        }
    }
}
