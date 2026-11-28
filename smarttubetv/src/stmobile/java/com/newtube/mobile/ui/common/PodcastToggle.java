package com.newtube.mobile.ui.common;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.util.AttributeSet;

import androidx.appcompat.widget.AppCompatImageButton;
import androidx.appcompat.widget.TooltipCompat;
import androidx.core.view.ViewCompat;

import com.liskovsoft.smartyoutubetv2.tv.R;
import com.newtube.mobile.player.PodcastMode;

public final class PodcastToggle extends AppCompatImageButton {
    private final SharedPreferences mPreferences;
    private final ColorStateList mDefaultTint;
    private final ColorStateList mActiveTint;
    private final SharedPreferences.OnSharedPreferenceChangeListener mListener =
            (preferences, key) -> refresh();

    public PodcastToggle(Context context, AttributeSet attrs) {
        super(context, attrs);
        mPreferences = PodcastMode.preferences(context);
        ColorStateList tint = getImageTintList();
        mDefaultTint = tint != null ? tint
                : ColorStateList.valueOf(context.getColor(R.color.mobile_color_on_surface));
        mActiveTint = ColorStateList.valueOf(context.getColor(tint == null
                ? R.color.mobile_color_cast_active : R.color.mobile_player_cast_active));
        setImageResource(R.drawable.ic_mobile_podcast);
        setBackgroundResource(R.drawable.bg_toolbar_touch);
        setScaleType(ScaleType.CENTER);
        setContentDescription(context.getText(R.string.mobile_podcast));
        TooltipCompat.setTooltipText(this, getContentDescription());
        setOnClickListener(view -> mPreferences.edit()
                .putBoolean(PodcastMode.ENABLED, !isSelected()).apply());
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        mPreferences.registerOnSharedPreferenceChangeListener(mListener);
        refresh();
    }

    @Override
    protected void onDetachedFromWindow() {
        mPreferences.unregisterOnSharedPreferenceChangeListener(mListener);
        super.onDetachedFromWindow();
    }

    private void refresh() {
        boolean enabled = mPreferences.getBoolean(PodcastMode.ENABLED, false);
        setSelected(enabled);
        setImageAlpha(enabled ? 255 : 155);
        setImageTintList(enabled ? mActiveTint : mDefaultTint);
        ViewCompat.setStateDescription(this, getContext().getText(enabled
                ? R.string.mobile_podcast_on : R.string.mobile_podcast_off));
    }
}
