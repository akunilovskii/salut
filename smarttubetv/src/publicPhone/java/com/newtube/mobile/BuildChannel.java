package com.newtube.mobile;

import android.app.Activity;
import android.app.NotificationManager;
import android.content.Context;
import android.os.Build;

import androidx.work.WorkManager;

import java.io.File;
import java.util.function.BiConsumer;

public final class BuildChannel {
    private BuildChannel() {}

    public static void onStart(Context context) {
        // Retire only the previous private installation's work and notifications.
        if (!new File(context.getNoBackupFilesDir(), "salut-preview-state.json").exists()) return;
        WorkManager.getInstance(context).cancelUniqueWork("salut-preview-poll");
        if (Build.VERSION.SDK_INT >= 26) {
            context.getSystemService(NotificationManager.class)
                    .deleteNotificationChannel("salut_preview_updates");
        }
    }

    public static void addMenu(Activity activity, BiConsumer<String, Runnable> addRow) {}

    public static void onForeground(Activity activity, Runnable refresh) {}
}
