package com.newtube.mobile.preview;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.SystemClock;
import androidx.annotation.Nullable;
import androidx.work.Constraints;
import androidx.work.ExistingPeriodicWorkPolicy;
import androidx.work.NetworkType;
import androidx.work.PeriodicWorkRequest;
import androidx.work.WorkManager;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import org.json.JSONArray;
import org.json.JSONObject;

/** Device-scoped, opt-in Salut preview channel. The bearer token never leaves the API origin. */
public final class PreviewChannel {
  private static final String API = "https://150.136.243.44/v1/previews";
  private static final String STATE_FILE = "salut-preview-state.json";
  private static final String PENDING_FILE = "salut-preview-pending-install";
  private static final String JOB = "salut-preview-poll";
  private static final long THROTTLE_MS = TimeUnit.MINUTES.toMillis(15);

  private static volatile long sLastPoll;
  private static volatile Listing sLastListing;
  private static volatile HttpURLConnection sDownloadConnection;
  private static volatile boolean sDownloadCancelled;
  private static volatile boolean sDownloadActive;
  private static volatile boolean sChecking;
  private static volatile long sGeneration;
  private static long sCheckId;
  private static boolean sStartupCleanupDone;

  public static final class Build {
    public final String id;
    public final String key;
    public final String title;
    public final String summary;
    public final String head;
    public final String sha256;
    public final int pr;
    public final int versionCode;
    public final long expiresAt;
    public final long createdAt;
    public final boolean stable;

    Build(
        String id,
        int pr,
        String key,
        String title,
        String summary,
        String head,
        String sha256,
        long expiresAt,
        long createdAt,
        int versionCode,
        boolean stable) {
      this.id = id;
      this.pr = pr;
      this.key = key;
      this.title = title;
      this.summary = summary;
      this.head = head;
      this.sha256 = sha256;
      this.expiresAt = expiresAt;
      this.createdAt = createdAt;
      this.versionCode = versionCode;
      this.stable = stable;
    }
  }

  public static final class Listing {
    public final List<Build> builds;
    public final Build stable;

    Listing(List<Build> builds, Build stable) {
      this.builds = builds;
      this.stable = stable;
    }
  }

  public interface Callback {
    void done(@Nullable Listing listing, @Nullable Exception error);
  }

  private PreviewChannel() {}

  private static File stateFile(Context context) {
    return new File(context.getNoBackupFilesDir(), STATE_FILE);
  }

  private static JSONObject readState(Context context) {
    try (FileInputStream in = new FileInputStream(stateFile(context));
        ByteArrayOutputStream out = new ByteArrayOutputStream()) {
      byte[] buffer = new byte[1024];
      int count;
      while ((count = in.read(buffer)) != -1) out.write(buffer, 0, count);
      return new JSONObject(new String(out.toByteArray(), StandardCharsets.UTF_8));
    } catch (Exception ignored) {
      return new JSONObject();
    }
  }

  private static void putState(JSONObject state, String key, Object value) {
    try {
      state.put(key, value);
    } catch (Exception error) {
      throw new IllegalStateException("Preview state unavailable");
    }
  }

  private static synchronized void writeState(Context context, JSONObject state) {
    File target = stateFile(context);
    File temporary = new File(target.getParentFile(), target.getName() + ".part");
    try (FileOutputStream out = new FileOutputStream(temporary)) {
      out.write(state.toString().getBytes(StandardCharsets.UTF_8));
      out.getFD().sync();
      if (!temporary.renameTo(target)) throw new IllegalStateException();
    } catch (Exception error) {
      temporary.delete();
      throw new IllegalStateException("Preview state unavailable");
    }
  }

  public static synchronized String token(Context context) {
    JSONObject state = readState(context);
    String existing = state.optString("token", "");
    if (validToken(existing)) return existing;

    byte[] random = new byte[32];
    new SecureRandom().nextBytes(random);
    String generated = hex(random);
    putState(state, "token", generated);
    putState(state, "enrolled", false);
    putState(state, "authorized", false);
    writeState(context, state);
    return generated;
  }

  public static String fingerprint(Context context) {
    return fingerprintForToken(token(context));
  }

  static String fingerprintForToken(String token) {
    if (!validToken(token)) throw new IllegalArgumentException("Invalid device token");
    try {
      byte[] digest =
          MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.US_ASCII));
      return hex(digest).substring(0, 32);
    } catch (Exception error) {
      throw new IllegalStateException(error);
    }
  }

  private static boolean validToken(String token) {
    return token != null && token.matches("[0-9a-f]{64}");
  }

  public static boolean isEnrolled(Context context) {
    return readState(context).optBoolean("enrolled", false);
  }

  public static boolean isAuthorized(Context context) {
    return readState(context).optBoolean("authorized", false);
  }

  public static void enroll(Context context) {
    token(context);
    JSONObject state = readState(context);
    putState(state, "enrolled", true);
    putState(state, "authorized", false);
    writeState(context, state);
    schedule(context);
  }

  public static void unlink(Context context) {
    synchronized (PreviewChannel.class) {
      sGeneration++;
      sCheckId++;
      sChecking = false;
      sLastListing = null;
      stateFile(context).delete();
    }
    WorkManager.getInstance(context).cancelUniqueWork(JOB);
    cancelDownload();
    deletePrivateApks(context);
    PreviewNotifications.clear(context);
  }

  public static void schedule(Context context) {
    if (!isEnrolled(context)) return;
    cleanPartials(context);
    PeriodicWorkRequest request =
        new PeriodicWorkRequest.Builder(PreviewPollWorker.class, 6, TimeUnit.HOURS)
            .setConstraints(
                new Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build();
    WorkManager.getInstance(context)
        .enqueueUniquePeriodicWork(JOB, ExistingPeriodicWorkPolicy.KEEP, request);
  }

  public static void check(Context context, @Nullable Callback callback, boolean force) {
    if (!isEnrolled(context)) {
      if (callback != null) callback.done(null, new IllegalStateException("Not enrolled"));
      return;
    }

    final long generation;
    final long checkId;
    long now = SystemClock.elapsedRealtime();
    synchronized (PreviewChannel.class) {
      if (!force && now - sLastPoll < THROTTLE_MS) {
        deliverCachedOrError(callback, "Check for builds again");
        return;
      }
      if (sChecking) {
        deliverCachedOrError(callback, "A preview check is already running");
        return;
      }
      sLastPoll = now;
      sChecking = true;
      checkId = ++sCheckId;
      generation = sGeneration;
    }

    Context app = context.getApplicationContext();
    new Thread(
            () -> {
              try {
                Listing listing = fetchListing(app, generation);
                synchronized (PreviewChannel.class) {
                  ensureCurrentLocked(app, generation);
                }
                if (callback != null) callback.done(listing, null);
              } catch (Exception error) {
                if (callback != null) callback.done(null, error);
              } finally {
                synchronized (PreviewChannel.class) {
                  if (checkId == sCheckId) sChecking = false;
                }
              }
            },
            "salut-preview-poll")
        .start();
  }

  static void deliverCachedOrError(@Nullable Callback callback, String message) {
    if (callback == null) return;
    Listing listing = sLastListing;
    if (listing != null) callback.done(listing, null);
    else callback.done(null, new java.io.IOException(message));
  }

  private static final class Revoked extends Exception {}

  public static Listing fetchListing(Context context) throws Exception {
    final long generation;
    synchronized (PreviewChannel.class) {
      generation = sGeneration;
    }
    return fetchListing(context, generation);
  }

  private static Listing fetchListing(Context context, long generation) throws Exception {
    assertCurrent(context, generation);
    cleanupAfterProcessStart(context);

    HttpURLConnection connection = apiConnection(API, token(context));
    try {
      int status = connection.getResponseCode();
      if (status == 401 || status == 403) {
        revoke(context, generation);
        throw new Revoked();
      }
      if (status != 200) {
        throw new java.io.IOException("Preview service returned " + status);
      }
      assertCurrent(context, generation);

      JSONObject root = new JSONObject(readText(connection.getInputStream()));
      JSONArray rows = root.getJSONArray("builds");
      List<Build> builds = new ArrayList<>();
      for (int i = 0; i < rows.length(); i++) {
        Build build = parse(rows.getJSONObject(i));
        if (build.expiresAt >= System.currentTimeMillis()) builds.add(build);
      }
      Build stable = root.isNull("stable") ? null : parseStable(root.getJSONObject("stable"));
      String installedHash = installedSha256(context, generation);

      synchronized (PreviewChannel.class) {
        ensureCurrentLocked(context, generation);
        JSONObject state = readState(context);
        putState(state, "authorized", true);
        writeState(context, state);
        if (!sDownloadActive) {
          cleanPartialsLocked(context);
          prunePrivateApksLocked(context, builds, stable);
        }
        Listing listing = new Listing(Collections.unmodifiableList(builds), stable);
        sLastListing = listing;
        PreviewNotifications.sync(context, builds, stable, installedHash);
        return listing;
      }
    } finally {
      connection.disconnect();
    }
  }

  private static Build parse(JSONObject object) throws Exception {
    String id = object.getString("id");
    String hash = object.getString("sha256");
    String head = object.getString("head");
    if (!validBuildId(id) || !validSha256(hash) || !validHead(head)) {
      throw new java.io.IOException("Invalid preview metadata");
    }
    int pr = object.getInt("pr");
    int versionCode = object.getInt("versionCode");
    if (pr < 1 || versionCode < 1) throw new java.io.IOException("Invalid preview metadata");
    return new Build(
        id,
        pr,
        object.getString("key"),
        object.getString("title"),
        object.getString("summary"),
        head,
        hash,
        object.getLong("expiresAt"),
        object.getLong("createdAt"),
        versionCode,
        false);
  }

  private static Build parseStable(JSONObject object) throws Exception {
    String hash = object.getString("sha256");
    int versionCode = object.getInt("versionCode");
    if (!"stable".equals(object.getString("id")) || !validSha256(hash) || versionCode < 1) {
      throw new java.io.IOException("Invalid stable metadata");
    }
    return new Build(
        "stable",
        0,
        "",
        object.getString("title"),
        "",
        "",
        hash,
        Long.MAX_VALUE,
        0,
        versionCode,
        true);
  }

  // A request may be cancelled before its thread starts or after the APK is cached.
  public static final class Download {
    private final long generation = sGeneration;
    private boolean cancelled;

    public void cancel(Context context) {
      synchronized (PreviewChannel.class) {
        cancelled = true;
        if (activeRequest == this) cancelDownload();
        if (awaitingHandoff == this) completeInstaller(context);
      }
    }

    public boolean claim(Context context) {
      synchronized (PreviewChannel.class) {
        if (awaitingHandoff != this
            || cancelled
            || generation != sGeneration
            || !isAuthorized(context)) return false;
        awaitingHandoff = null;
        return true;
      }
    }
  }

  private static Download activeRequest;
  private static Download awaitingHandoff;

  public interface Progress {
    void update(long bytes, long size);
  }

  public static File download(Context context, Build build, Download request, Progress progress) throws Exception {
    long generation = beginDownload(context, request);
    File directory = new File(context.getCacheDir(), "private-previews");
    File partial = new File(directory, build.sha256 + ".part");
    File apk = new File(directory, build.sha256 + ".apk");
    try {
      assertDownloadCurrent(context, generation);
      if (build.expiresAt < System.currentTimeMillis()) {
        throw new java.io.IOException("Build expired");
      }
      if (!directory.isDirectory() && !directory.mkdirs()) {
        throw new java.io.IOException("Cache unavailable");
      }

      HttpURLConnection metadata = apiConnection(API + "/" + build.id, token(context));
      setDownloadConnection(context, generation, metadata);
      String target;
      try {
        int status = metadata.getResponseCode();
        assertDownloadCurrent(context, generation);
        if (status == 401 || status == 403) {
          revoke(context, generation);
          throw new Revoked();
        }
        if (status == 404 || status == 410) {
          deleteCachedApk(context, build.sha256);
          throw new java.io.IOException("Build expired or withdrawn");
        }
        if (status != 200) throw new java.io.IOException("Download link unavailable");

        JSONObject response = new JSONObject(readText(metadata.getInputStream()));
        if (!build.sha256.equals(response.getString("sha256"))
            || response.getLong("expiresAt") < System.currentTimeMillis()) {
          throw new java.io.IOException("Download metadata changed");
        }
        target = response.getString("url");
      } finally {
        clearDownloadConnection(metadata);
        metadata.disconnect();
      }

      URL url = new URL(target);
      if (!allowed(url)) throw new java.io.IOException("Unapproved download host");
      boolean downloaded = false;
      for (int redirects = 0; redirects <= 5; redirects++) {
        assertDownloadCurrent(context, generation);
        HttpURLConnection artifact = (HttpURLConnection) url.openConnection();
        setDownloadConnection(context, generation, artifact);
        artifact.setInstanceFollowRedirects(false);
        artifact.setConnectTimeout(15000);
        artifact.setReadTimeout(30000);
        int status = artifact.getResponseCode();
        assertDownloadCurrent(context, generation);
        if (status >= 300 && status < 400) {
          String location = artifact.getHeaderField("Location");
          clearDownloadConnection(artifact);
          artifact.disconnect();
          if (location == null) throw new java.io.IOException("Invalid redirect");
          url = new URL(url, location);
          if (!allowed(url)) throw new java.io.IOException("Unapproved redirect");
          continue;
        }
        if (status != 200) throw new java.io.IOException("APK download failed");

        try (InputStream in = artifact.getInputStream();
            FileOutputStream out = new FileOutputStream(partial)) {
          byte[] buffer = new byte[65536];
          int size = artifact.getContentLength();
          long nextUpdate = 0;
          long total = 0;
          int count;
          while ((count = in.read(buffer)) != -1) {
            assertDownloadCurrent(context, generation);
            total += count;
            if (total > 300L * 1024 * 1024) {
              throw new java.io.IOException("APK too large");
            }
            out.write(buffer, 0, count);
            long now = android.os.SystemClock.elapsedRealtime();
            if (now >= nextUpdate || total == size) {
              progress.update(total, size);
              nextUpdate = now + 100;
            }
          }
          out.getFD().sync();
        } finally {
          clearDownloadConnection(artifact);
          artifact.disconnect();
        }
        downloaded = true;
        break;
      }

      if (!downloaded || !build.sha256.equals(sha256(partial))) {
        throw new java.io.IOException("APK checksum mismatch");
      }
      assertDownloadCurrent(context, generation);
      verifyPackage(context, partial, build);
      synchronized (PreviewChannel.class) {
        ensureDownloadCurrentLocked(context, generation);
        if (!partial.renameTo(apk)) throw new java.io.IOException("APK cache replace failed");
        markInstallerPending(context, build.sha256);
        awaitingHandoff = request;
        deleteOtherApksLocked(context, apk);
      }
      return apk;
    } catch (Exception error) {
      partial.delete();
      if (!build.sha256.equals(pendingInstallSha(context))) apk.delete();
      throw error;
    } finally {
      synchronized (PreviewChannel.class) {
        releaseDownloadSlot();
      }
    }
  }

  private static long beginDownload(Context context, Download request) throws Exception {
    synchronized (PreviewChannel.class) {
      if (!isEnrolled(context)) throw new java.io.IOException("Preview device is not enrolled");
      if (request.cancelled || request.generation != sGeneration) {
        throw new java.io.IOException("Cancelled download");
      }
      if (!tryAcquireDownloadSlot()) {
        throw new java.io.IOException("A preview download is already running");
      }
      if (pendingInstallSha(context) != null) {
        releaseDownloadSlot();
        throw new java.io.IOException("Finish or cancel the current installation first");
      }
      activeRequest = request;
      return sGeneration;
    }
  }

  static synchronized boolean tryAcquireDownloadSlot() {
    if (sDownloadActive) return false;
    sDownloadActive = true;
    sDownloadCancelled = false;
    return true;
  }

  static synchronized void releaseDownloadSlot() {
    sDownloadConnection = null;
    activeRequest = null;
    sDownloadActive = false;
    sDownloadCancelled = false;
  }

  static synchronized boolean canCleanPartials() {
    return !sDownloadActive;
  }

  private static void setDownloadConnection(
      Context context, long generation, HttpURLConnection connection) throws Exception {
    synchronized (PreviewChannel.class) {
      ensureCurrentLocked(context, generation);
      sDownloadConnection = connection;
    }
  }

  private static void clearDownloadConnection(HttpURLConnection connection) {
    synchronized (PreviewChannel.class) {
      if (sDownloadConnection == connection) sDownloadConnection = null;
    }
  }

  private static void ensureCurrentLocked(Context context, long generation) throws Exception {
    if (generation != sGeneration || !isEnrolled(context)) {
      throw new java.io.IOException("Preview request was cancelled");
    }
  }

  private static void ensureDownloadCurrentLocked(Context context, long generation)
      throws Exception {
    ensureCurrentLocked(context, generation);
    if (sDownloadCancelled) throw new java.io.IOException("Preview download was cancelled");
  }

  private static void assertCurrent(Context context, long generation) throws Exception {
    synchronized (PreviewChannel.class) {
      ensureCurrentLocked(context, generation);
    }
  }

  private static void assertDownloadCurrent(Context context, long generation) throws Exception {
    synchronized (PreviewChannel.class) {
      ensureCurrentLocked(context, generation);
      if (sDownloadCancelled) throw new java.io.IOException("Preview download was cancelled");
    }
  }

  public static void cancelDownload() {
    HttpURLConnection connection;
    synchronized (PreviewChannel.class) {
      if (!sDownloadActive) return;
      sDownloadCancelled = true;
      connection = sDownloadConnection;
    }
    if (connection != null) connection.disconnect();
  }

  static boolean allowed(URL url) {
    return allowedDownloadUrl(url.getProtocol(), url.getHost())
        && url.getUserInfo() == null
        && (url.getPort() == -1 || url.getPort() == 443);
  }

  private static void verifyPackage(Context context, File apk, Build build) throws Exception {
    PackageManager manager = context.getPackageManager();
    int signingFlags =
        android.os.Build.VERSION.SDK_INT >= 28
            ? PackageManager.GET_SIGNING_CERTIFICATES
            : PackageManager.GET_SIGNATURES;
    PackageInfo downloaded;
    if (android.os.Build.VERSION.SDK_INT >= 33) {
      downloaded =
          manager.getPackageArchiveInfo(
              apk.getAbsolutePath(), PackageManager.PackageInfoFlags.of(signingFlags));
    } else {
      downloaded = manager.getPackageArchiveInfo(apk.getAbsolutePath(), signingFlags);
    }
    if (downloaded == null || !context.getPackageName().equals(downloaded.packageName)) {
      throw new java.io.IOException("Unexpected package");
    }
    long versionCode =
        android.os.Build.VERSION.SDK_INT >= 28
            ? downloaded.getLongVersionCode()
            : downloaded.versionCode;
    if (versionCode != build.versionCode) throw new java.io.IOException("Unexpected version");

    PackageInfo installed;
    if (android.os.Build.VERSION.SDK_INT >= 33) {
      installed =
          manager.getPackageInfo(
              context.getPackageName(), PackageManager.PackageInfoFlags.of(signingFlags));
    } else {
      installed = manager.getPackageInfo(context.getPackageName(), signingFlags);
    }
    android.content.pm.Signature[] downloadedSigners =
        android.os.Build.VERSION.SDK_INT >= 28
            ? downloaded.signingInfo.getApkContentsSigners()
            : downloaded.signatures;
    android.content.pm.Signature[] installedSigners =
        android.os.Build.VERSION.SDK_INT >= 28
            ? installed.signingInfo.getApkContentsSigners()
            : installed.signatures;
    if (downloadedSigners == null
        || installedSigners == null
        || downloadedSigners.length == 0
        || installedSigners.length == 0
        || downloadedSigners.length != installedSigners.length) {
      throw new java.io.IOException("Signing identity mismatch");
    }
    Comparator<android.content.pm.Signature> order =
        Comparator.comparing(android.content.pm.Signature::toCharsString);
    java.util.Arrays.sort(downloadedSigners, order);
    java.util.Arrays.sort(installedSigners, order);
    for (int i = 0; i < downloadedSigners.length; i++) {
      if (!downloadedSigners[i].equals(installedSigners[i])) {
        throw new java.io.IOException("Signing identity mismatch");
      }
    }

    long installedVersion =
        android.os.Build.VERSION.SDK_INT >= 28
            ? installed.getLongVersionCode()
            : installed.versionCode;
    if (versionCode < installedVersion) throw new java.io.IOException("Downgrade refused");
  }

  public static File cachedApk(Context context, String sha256) {
    File apk = new File(new File(context.getCacheDir(), "private-previews"), sha256 + ".apk");
    return apk.isFile() ? apk : null;
  }

  public static void deleteCachedApk(Context context, String sha256) {
    synchronized (PreviewChannel.class) {
      if (!sha256.equals(pendingInstallSha(context))) {
        File apk = cachedApk(context, sha256);
        if (apk != null) apk.delete();
      }
    }
  }

  public static void markInstallerPending(Context context, String sha256) {
    if (!validSha256(sha256)) throw new IllegalArgumentException("Invalid APK digest");
    synchronized (PreviewChannel.class) {
      awaitingHandoff = null;
      writeNoBackup(context, PENDING_FILE, sha256 + "\n" + System.currentTimeMillis());
    }
  }

  public static void completeInstaller(Context context) {
    synchronized (PreviewChannel.class) {
      awaitingHandoff = null;
      new File(context.getNoBackupFilesDir(), PENDING_FILE).delete();
      deleteAllPrivateApksLocked(context);
    }
  }

  @Nullable
  public static String pendingInstallerSha(Context context) {
    synchronized (PreviewChannel.class) {
      return pendingInstallSha(context);
    }
  }

  private static String pendingInstallSha(Context context) {
    File marker = new File(context.getNoBackupFilesDir(), PENDING_FILE);
    try (FileInputStream in = new FileInputStream(marker);
        ByteArrayOutputStream out = new ByteArrayOutputStream()) {
      byte[] buffer = new byte[256];
      int count;
      while ((count = in.read(buffer)) != -1) out.write(buffer, 0, count);
      String[] values = new String(out.toByteArray(), StandardCharsets.US_ASCII).split("\\n");
      if (values.length < 1 || !validSha256(values[0])) {
        marker.delete();
        return null;
      }
      return values[0];
    } catch (Exception ignored) {
      return null;
    }
  }

  private static void writeNoBackup(Context context, String name, String value) {
    File file = new File(context.getNoBackupFilesDir(), name);
    try (FileOutputStream out = new FileOutputStream(file)) {
      out.write(value.getBytes(StandardCharsets.US_ASCII));
      out.getFD().sync();
    } catch (Exception error) {
      file.delete();
      throw new IllegalStateException("Preview state unavailable");
    }
  }

  public static boolean wasNotificationPermissionRequested(Context context) {
    return readState(context).optBoolean("notificationPermissionRequested", false);
  }

  public static void markNotificationPermissionRequested(Context context) {
    synchronized (PreviewChannel.class) {
      JSONObject state = readState(context);
      putState(state, "notificationPermissionRequested", true);
      writeState(context, state);
    }
  }

  static boolean validBuildId(String id) {
    return id != null && id.matches("[0-9]+");
  }

  static boolean validSha256(String hash) {
    return hash != null && hash.matches("[0-9a-f]{64}");
  }

  static boolean validHead(String head) {
    return head != null && head.matches("[0-9a-f]{40}");
  }

  static boolean allowedDownloadUrl(String scheme, String host) {
    if (scheme == null || host == null || !"https".equalsIgnoreCase(scheme)) return false;
    String hostname = host.toLowerCase(Locale.ROOT);
    return hostname.equals("github.com")
        || (hostname.endsWith(".githubusercontent.com")
            && !hostname.equals("githubusercontent.com"))
        || (hostname.endsWith(".blob.core.windows.net")
            && !hostname.equals("blob.core.windows.net"));
  }

  public static String installedSha256(Context context) {
    long generation;
    synchronized (PreviewChannel.class) {
      generation = sGeneration;
    }
    return installedSha256(context, generation);
  }

  private static String installedSha256(Context context, long generation) {
    try {
      PackageInfo installed;
      if (android.os.Build.VERSION.SDK_INT >= 33) {
        installed =
            context
                .getPackageManager()
                .getPackageInfo(context.getPackageName(), PackageManager.PackageInfoFlags.of(0));
      } else {
        installed = context.getPackageManager().getPackageInfo(context.getPackageName(), 0);
      }
      long stamp = installed.lastUpdateTime;
      synchronized (PreviewChannel.class) {
        ensureCurrentLocked(context, generation);
        JSONObject state = readState(context);
        if (state.optLong("installedStamp", -1) == stamp
            && validSha256(state.optString("installedSha", ""))) {
          return state.optString("installedSha");
        }
      }

      String hash = sha256(new File(installed.applicationInfo.sourceDir));
      synchronized (PreviewChannel.class) {
        ensureCurrentLocked(context, generation);
        JSONObject state = readState(context);
        putState(state, "installedStamp", stamp);
        putState(state, "installedSha", hash);
        writeState(context, state);
      }
      return hash;
    } catch (Exception error) {
      return "";
    }
  }

  public static boolean isInstalled(Context context, Build build) {
    return build.sha256.equals(installedSha256(context));
  }

  private static void cleanupAfterProcessStart(Context context) {
    synchronized (PreviewChannel.class) {
      if (sStartupCleanupDone) return;
      cleanupOrphanedApks(context);
      sStartupCleanupDone = true;
    }
  }

  private static void cleanupOrphanedApks(Context context) {
    File directory = new File(context.getCacheDir(), "private-previews");
    File[] files = directory.listFiles();
    if (files == null) return;
    String pending = pendingInstallSha(context);
    for (File file : files) {
      if (file.getName().endsWith(".part")) {
        if (!sDownloadActive) file.delete();
      } else if (file.getName().endsWith(".apk")) {
        String hash = file.getName().substring(0, file.getName().length() - 4);
        if (!hash.equals(pending)) file.delete();
      }
    }
  }

  private static void cleanPartials(Context context) {
    synchronized (PreviewChannel.class) {
      cleanPartialsLocked(context);
    }
  }

  private static void cleanPartialsLocked(Context context) {
    if (!canCleanPartials()) return;
    File directory = new File(context.getCacheDir(), "private-previews");
    File[] files = directory.listFiles();
    if (files != null) {
      for (File file : files) {
        if (file.getName().endsWith(".part")) file.delete();
      }
    }
  }

  private static void prunePrivateApksLocked(
      Context context, List<Build> builds, @Nullable Build stable) {
    Set<String> keep = new HashSet<>();
    for (Build build : builds) keep.add(build.sha256);
    if (stable != null) keep.add(stable.sha256);
    String pending = pendingInstallSha(context);
    if (pending != null) keep.add(pending);

    File directory = new File(context.getCacheDir(), "private-previews");
    File[] files = directory.listFiles();
    if (files != null) {
      for (File file : files) {
        if (file.getName().endsWith(".apk")) {
          String hash = file.getName().substring(0, file.getName().length() - 4);
          if (!keep.contains(hash)) file.delete();
        }
      }
    }
  }

  private static void deleteOtherApksLocked(Context context, File keepFile) {
    String pending = pendingInstallSha(context);
    File directory = new File(context.getCacheDir(), "private-previews");
    File[] files = directory.listFiles();
    if (files != null) {
      for (File file : files) {
        if (!file.getName().endsWith(".apk") || file.equals(keepFile)) continue;
        String hash = file.getName().substring(0, file.getName().length() - 4);
        if (!hash.equals(pending)) file.delete();
      }
    }
  }

  private static void deleteAllPrivateApksLocked(Context context) {
    File directory = new File(context.getCacheDir(), "private-previews");
    File[] files = directory.listFiles();
    if (files != null) for (File file : files) file.delete();
    if (directory.exists()) directory.delete();
  }

  public static void deletePrivateApks(Context context) {
    synchronized (PreviewChannel.class) {
      String pending = pendingInstallSha(context);
      File directory = new File(context.getCacheDir(), "private-previews");
      File[] files = directory.listFiles();
      if (files != null) {
        for (File file : files) {
          if (sDownloadActive && file.getName().endsWith(".part")) continue;
          if (pending == null || !file.getName().equals(pending + ".apk")) file.delete();
        }
      }
      if (directory.exists() && directory.list() != null && directory.list().length == 0) {
        directory.delete();
      }
    }
  }

  private static void revoke(Context context, long generation) {
    synchronized (PreviewChannel.class) {
      if (generation != sGeneration) return;
      sGeneration++;
      sCheckId++;
      sChecking = false;
      sLastListing = null;
      JSONObject state = readState(context);
      putState(state, "authorized", false);
      putState(state, "enrolled", false);
      writeState(context, state);
    }
    WorkManager.getInstance(context).cancelUniqueWork(JOB);
    cancelDownload();
    deletePrivateApks(context);
    PreviewNotifications.clear(context);
  }

  private static HttpURLConnection apiConnection(String address, String bearer) throws Exception {
    URL url = new URL(address);
    if (!"https".equals(url.getProtocol()) || !"150.136.243.44".equals(url.getHost())) {
      throw new java.io.IOException("Invalid API origin");
    }
    HttpURLConnection connection = (HttpURLConnection) url.openConnection();
    connection.setInstanceFollowRedirects(false);
    connection.setConnectTimeout(12000);
    connection.setReadTimeout(20000);
    connection.setRequestProperty("Authorization", "Bearer " + bearer);
    connection.setRequestProperty("Accept", "application/json");
    return connection;
  }

  private static String readText(InputStream input) throws Exception {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    byte[] buffer = new byte[8192];
    int count;
    while ((count = input.read(buffer)) != -1) {
      if (out.size() + count > 1024 * 1024) throw new java.io.IOException("Response too large");
      out.write(buffer, 0, count);
    }
    return new String(out.toByteArray(), StandardCharsets.UTF_8);
  }

  private static String sha256(File file) throws Exception {
    MessageDigest digest = MessageDigest.getInstance("SHA-256");
    try (InputStream in = new FileInputStream(file)) {
      byte[] buffer = new byte[65536];
      int count;
      while ((count = in.read(buffer)) != -1) digest.update(buffer, 0, count);
    }
    return hex(digest.digest());
  }

  private static String hex(byte[] value) {
    StringBuilder result = new StringBuilder(value.length * 2);
    for (byte item : value) result.append(String.format(Locale.ROOT, "%02x", item & 255));
    return result.toString();
  }
}
