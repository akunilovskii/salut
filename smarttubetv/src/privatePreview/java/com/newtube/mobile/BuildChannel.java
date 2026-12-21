package com.newtube.mobile;

import android.app.Activity;
import android.content.Context;

import com.liskovsoft.smartyoutubetv2.tv.R;
import com.newtube.mobile.preview.PreviewChannel;
import com.newtube.mobile.ui.preview.PreviewActivity;

import java.util.function.BiConsumer;

public final class BuildChannel {
    private BuildChannel() {}

    public static void onStart(Context context) {
        // A public installation may have cancelled this device's periodic work.
        if (PreviewChannel.isEnrolled(context)) PreviewChannel.schedule(context);
    }

    public static void addMenu(Activity activity, BiConsumer<String, Runnable> addRow) {
        if (PreviewChannel.isAuthorized(activity)) {
            addRow.accept(activity.getString(R.string.preview_menu),
                    () -> activity.startActivity(PreviewActivity.intent(activity, false)));
        }
    }

    public static void onForeground(Activity activity, Runnable refresh) {
        if (!PreviewChannel.isEnrolled(activity)) return;
        PreviewChannel.check(activity, (listing, error) -> activity.runOnUiThread(() -> {
            if (!activity.isFinishing() && !activity.isDestroyed()) refresh.run();
        }), false);
    }
}
