package com.newtube.mobile.ui.common;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.util.AttributeSet;

import androidx.appcompat.widget.AppCompatImageButton;
import androidx.appcompat.widget.TooltipCompat;
import androidx.core.view.ViewCompat;

import com.google.android.material.snackbar.Snackbar;
import com.liskovsoft.smartyoutubetv2.tv.R;
import com.newtube.mobile.player.PodcastMode;

public final class PodcastToggle extends AppCompatImageButton {
    private static final int HINT_DURATION_MS = 3_500;

    private final SharedPreferences mPreferences;
    private final ColorStateList mActiveTint;
    private Snackbar mHint;
    private final SharedPreferences.OnSharedPreferenceChangeListener mListener =
            (preferences, key) -> refresh();

    public PodcastToggle(Context context, AttributeSet attrs) {
        super(context, attrs);
        mPreferences = PodcastMode.preferences(context);
        ColorStateList tint = getImageTintList();
        mActiveTint = ColorStateList.valueOf(context.getColor(tint == null
                ? R.color.mobile_color_cast_active : R.color.mobile_player_cast_active));
        setBackgroundResource(R.drawable.bg_toolbar_touch);
        setScaleType(ScaleType.CENTER);
        setContentDescription(context.getText(R.string.mobile_podcast));
        TooltipCompat.setTooltipText(this, getContentDescription());
        setOnClickListener(view -> {
            boolean enabled = !mPreferences.getBoolean(PodcastMode.ENABLED, false);
            mPreferences.edit().putBoolean(PodcastMode.ENABLED, enabled).apply();
            if (enabled && isShown() && isAttachedToWindow()) {
                showHint();
            }
        });
        refresh();
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        mPreferences.registerOnSharedPreferenceChangeListener(mListener);
        refresh();
    }

    @Override
    protected void onDetachedFromWindow() {
        dismissHint();
        mPreferences.unregisterOnSharedPreferenceChangeListener(mListener);
        super.onDetachedFromWindow();
    }

    @Override
    public void onVisibilityAggregated(boolean isVisible) {
        super.onVisibilityAggregated(isVisible);
        if (!isVisible) {
            dismissHint();
        }
    }

    private void showHint() {
        dismissHint();
        mHint = MobileSnackbar.showTransient(this, getContext().getText(R.string.mobile_podcast_hint),
                null, null, HINT_DURATION_MS);
    }

    private void dismissHint() {
        if (mHint != null) {
            mHint.dismiss();
            mHint = null;
        }
    }

    private void refresh() {
        boolean enabled = mPreferences.getBoolean(PodcastMode.ENABLED, false);
        setSelected(enabled);
        boolean dark = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        setImageTintList(enabled ? mActiveTint : null);
        setImageResource(enabled || dark ? R.drawable.ic_mobile_podcast
                : R.drawable.ic_mobile_podcast_outlined);
        if (!enabled) {
            dismissHint();
        }
        ViewCompat.setStateDescription(this, getContext().getText(enabled
                ? R.string.mobile_podcast_on : R.string.mobile_podcast_off));
    }
}
