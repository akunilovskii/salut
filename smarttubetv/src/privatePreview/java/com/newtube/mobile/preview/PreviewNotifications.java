package com.newtube.mobile.preview;

import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import com.liskovsoft.smartyoutubetv2.tv.R;
import com.newtube.mobile.ui.preview.PreviewActivity;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** Notifications deduplicate by APK SHA and cancel when a task expires or is withdrawn. */
final class PreviewNotifications {
  private static final String CHANNEL = "salut_preview_updates";
  private static final String SEEN_FILE = "salut-preview-notified-shas";
  private static final String ACTIVE_FILE = "salut-preview-active-notices";

  private PreviewNotifications() {}

  static void sync(
      Context context,
      List<PreviewChannel.Build> builds,
      PreviewChannel.Build stable,
      String installedSha) {
    LinkedHashMap<String, PreviewChannel.Build> candidates = new LinkedHashMap<>();
    for (PreviewChannel.Build build : builds) {
      if (!build.sha256.equals(installedSha)) candidates.put(build.sha256, build);
    }
    if (stable != null && !stable.sha256.equals(installedSha)) {
      candidates.putIfAbsent(stable.sha256, stable);
    }

    Set<String> active = new LinkedHashSet<>(readLines(context, ACTIVE_FILE));
    for (String oldSha : active) {
      if (!candidates.containsKey(oldSha)) cancel(context, oldSha);
    }
    writeLines(context, ACTIVE_FILE, candidates.keySet());

    for (PreviewChannel.Build build : candidates.values()) {
      if (!wasNotified(context, build.sha256) && post(context, build)) {
        markNotified(context, build.sha256);
      }
    }
  }

  private static boolean wasNotified(Context context, String sha256) {
    return readLines(context, SEEN_FILE).contains(sha256);
  }

  private static void markNotified(Context context, String sha256) {
    Set<String> seen = new LinkedHashSet<>(readLines(context, SEEN_FILE));
    seen.add(sha256);
    writeLines(context, SEEN_FILE, seen);
  }

  static void clear(Context context) {
    for (String sha256 : readLines(context, ACTIVE_FILE)) cancel(context, sha256);
    new File(context.getNoBackupFilesDir(), ACTIVE_FILE).delete();
    new File(context.getNoBackupFilesDir(), SEEN_FILE).delete();
  }

  private static boolean post(Context context, PreviewChannel.Build build) {
    NotificationManager manager =
        (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
    if (manager == null || !NotificationManagerCompat.from(context).areNotificationsEnabled()) {
      return false;
    }
    if (Build.VERSION.SDK_INT >= 26) {
      manager.createNotificationChannel(
          new NotificationChannel(
              CHANNEL,
              context.getString(R.string.preview_notification_channel),
              NotificationManager.IMPORTANCE_DEFAULT));
    }

    Intent intent = PreviewActivity.intent(context, false, build.sha256);
    PendingIntent tap =
        PendingIntent.getActivity(
            context,
            notificationId(build.sha256),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    String text =
        build.stable
            ? context.getString(R.string.preview_notification_stable, build.title)
            : build.key + " · " + build.title;
    try {
      manager.notify(
          notificationId(build.sha256),
          new NotificationCompat.Builder(context, CHANNEL)
              .setSmallIcon(R.drawable.ic_mobile_update)
              .setContentTitle(context.getString(R.string.preview_notification_title))
              .setContentText(text)
              .setContentIntent(tap)
              .setAutoCancel(true)
              .addAction(0, context.getString(R.string.preview_notification_open), tap)
              .build());
      return true;
    } catch (SecurityException ignored) {
      return false;
    }
  }

  private static int notificationId(String sha256) {
    return (int) Long.parseLong(sha256.substring(0, 8), 16);
  }

  private static void cancel(Context context, String sha256) {
    NotificationManager manager =
        (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
    if (manager != null && PreviewChannel.validSha256(sha256)) {
      manager.cancel(notificationId(sha256));
    }
  }

  private static List<String> readLines(Context context, String filename) {
    File file = new File(context.getNoBackupFilesDir(), filename);
    List<String> values = new ArrayList<>();
    try (FileInputStream in = new FileInputStream(file)) {
      byte[] buffer = new byte[64 * 1024];
      int count;
      StringBuilder text = new StringBuilder();
      while ((count = in.read(buffer)) != -1) {
        text.append(new String(buffer, 0, count, StandardCharsets.US_ASCII));
      }
      for (String line : text.toString().split("\\n")) {
        if (PreviewChannel.validSha256(line)) values.add(line);
      }
    } catch (Exception ignored) {
    }
    return values;
  }

  private static void writeLines(Context context, String filename, Iterable<String> values) {
    File file = new File(context.getNoBackupFilesDir(), filename);
    try (FileOutputStream out = new FileOutputStream(file)) {
      for (String value : values) {
        out.write(value.getBytes(StandardCharsets.US_ASCII));
        out.write('\n');
      }
      out.getFD().sync();
    } catch (Exception ignored) {
      file.delete();
    }
  }
}
