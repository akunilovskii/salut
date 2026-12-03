package com.newtube.mobile.ui.browse;

import android.content.Context;
import android.util.AttributeSet;
import android.view.View;

import com.google.android.material.bottomnavigation.BottomNavigationView;

public final class PhoneBottomNavigation extends BottomNavigationView {
    public PhoneBottomNavigation(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        super.onLayout(changed, left, top, right, bottom);
        // Material can restore a title tooltip whenever its menu presenter rebinds an item.
        for (int i = 0; i < getMenu().size(); i++) {
            View item = findViewById(getMenu().getItem(i).getItemId());
            if (item != null && item != this) BottomTabMenu.clearTooltip(item);
        }
    }
}
