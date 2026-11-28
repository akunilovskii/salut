package com.newtube.mobile.player;

import android.content.Context;
import android.content.SharedPreferences;

public final class PodcastMode {
    public static final String ENABLED = "enabled";

    private PodcastMode() {
    }

    public static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences("mobile_podcast", Context.MODE_PRIVATE);
    }

    public static boolean isEnabled(Context context) {
        return preferences(context).getBoolean(ENABLED, false);
    }
}
