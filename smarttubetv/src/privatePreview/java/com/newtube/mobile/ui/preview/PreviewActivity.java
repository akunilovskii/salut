package com.newtube.mobile.ui.preview;

import android.Manifest;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.SearchView;
import android.widget.TextView;
import androidx.annotation.Nullable;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import com.liskovsoft.sharedutils.helpers.FileHelpers;
import com.liskovsoft.smartyoutubetv2.tv.R;
import com.newtube.mobile.preview.PreviewChannel;
import com.newtube.mobile.ui.common.MobileActivity;
import com.newtube.mobile.update.AppUpdates;
import java.io.File;
import java.text.DateFormat;
import java.util.Date;

/** Private preview enrollment screen and explicitly user-driven build installer. */
public final class PreviewActivity extends MobileActivity {
  private static final String EXTRA_SHA = "salut.preview.sha256";
  private static final int INSTALL_REQUEST = 4711;
  private static final int NOTIFICATION_PERMISSION_REQUEST = 4712;

  private LinearLayout content;
  private TextView screenTitle;
  private String selectedSha;
  private PreviewChannel.Download download;
  private LinearLayout downloadControls;
  private boolean installerPending;

  public static Intent intent(Context context, boolean activate) {
    return intent(context, activate, null);
  }

  public static Intent intent(Context context, boolean activate, @Nullable String sha256) {
    Intent intent = new Intent(context, PreviewActivity.class);
    if (activate) {
      intent.setData(Uri.parse("salut-preview://activate"));
    } else if (sha256 != null) {
      intent.putExtra(EXTRA_SHA, sha256);
    }
    return intent;
  }

  @Override
  protected void onCreate(@Nullable Bundle state) {
    super.onCreate(state);
    boolean activation = isActivation(getIntent().getData());
    selectedSha = getIntent().getData() == null ? getIntent().getStringExtra(EXTRA_SHA) : null;
    String pendingSha = PreviewChannel.pendingInstallerSha(this);
    if (!activation && !PreviewChannel.isEnrolled(this) && pendingSha == null) {
      finish();
      return;
    }
    if (getIntent().getData() != null && !activation) {
      finish();
      return;
    }

    int padding = (int) (20 * getResources().getDisplayMetrics().density);
    int touchTarget = (int) (48 * getResources().getDisplayMetrics().density);

    LinearLayout root = new LinearLayout(this);
    root.setOrientation(LinearLayout.VERTICAL);

    LinearLayout header = new LinearLayout(this);
    header.setOrientation(LinearLayout.HORIZONTAL);
    header.setGravity(Gravity.CENTER_VERTICAL);

    ImageButton closeButton = new ImageButton(this);
    closeButton.setLayoutParams(new LinearLayout.LayoutParams(touchTarget, touchTarget));
    closeButton.setBackgroundResource(R.drawable.bg_toolbar_touch);
    closeButton.setImageResource(R.drawable.ic_sheet_close);
    closeButton.setContentDescription(getString(R.string.mobile_sheet_close));
    closeButton.setScaleType(android.widget.ImageView.ScaleType.CENTER);
    closeButton.setOnClickListener(view -> finish());
    header.addView(closeButton);

    screenTitle = new TextView(this);
    screenTitle.setTextSize(24);
    screenTitle.setGravity(Gravity.CENTER_VERTICAL);
    screenTitle.setPadding(padding, 0, 0, 0);
    header.addView(screenTitle, new LinearLayout.LayoutParams(0, touchTarget, 1));
    root.addView(header, new LinearLayout.LayoutParams(-1, touchTarget));

    downloadControls = new LinearLayout(this);
    downloadControls.setOrientation(LinearLayout.VERTICAL);
    root.addView(downloadControls);

    ScrollView scroll = new ScrollView(this);
    content = new LinearLayout(this);
    content.setOrientation(LinearLayout.VERTICAL);
    content.setPadding(0, padding, 0, padding);
    scroll.addView(content);
    scroll.setClipToPadding(true);
    ViewCompat.setOnApplyWindowInsetsListener(
        root,
        (view, insets) -> {
          int topInset =
              insets.getInsets(
                      WindowInsetsCompat.Type.statusBars()
                          | WindowInsetsCompat.Type.displayCutout())
                  .top;
          if (view.getPaddingLeft() != padding
              || view.getPaddingTop() != topInset
              || view.getPaddingRight() != padding
              || view.getPaddingBottom() != 0) {
            view.setPadding(padding, topInset, padding, 0);
          }
          return insets;
        });
    root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
    setContentView(root);
    ViewCompat.requestApplyInsets(root);

    if (activation) {
      showActivation();
    } else if (pendingSha != null) {
      showPendingInstaller(pendingSha);
    } else {
      checkBuilds();
    }
  }

  @Override
  protected void onNewIntent(Intent intent) {
    super.onNewIntent(intent);
    setIntent(intent);
    if (isActivation(intent.getData())) {
      selectedSha = null;
      resetContent();
      showActivation();
    } else if (intent.getData() == null && PreviewChannel.pendingInstallerSha(this) != null) {
      selectedSha = null;
      resetContent();
      showPendingInstaller(PreviewChannel.pendingInstallerSha(this));
    } else if (intent.getData() == null && PreviewChannel.isEnrolled(this)) {
      selectedSha = intent.getStringExtra(EXTRA_SHA);
      checkBuilds();
    } else {
      finish();
    }
  }

  private boolean isActivation(@Nullable Uri uri) {
    return uri != null
        && "salut-preview".equals(uri.getScheme())
        && "activate".equals(uri.getEncodedAuthority())
        && (uri.getEncodedPath() == null || uri.getEncodedPath().isEmpty())
        && uri.getEncodedQuery() == null
        && uri.getEncodedFragment() == null;
  }

  private void showActivation() {
    title(R.string.preview_title);
    text(R.string.preview_enroll_explanation);
    text(getString(R.string.preview_fingerprint, PreviewChannel.fingerprint(this)))
        .setTextIsSelectable(true);
    button(
        R.string.preview_copy_fingerprint,
        () -> {
          ClipboardManager clipboard = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
          clipboard.setPrimaryClip(
              ClipData.newPlainText("Salut device fingerprint", PreviewChannel.fingerprint(this)));
        });
    button(R.string.preview_check_authorization, this::checkBuilds);
    if (PreviewChannel.isEnrolled(this)) {
      button(
          R.string.preview_unlink,
          () -> {
            PreviewChannel.unlink(this);
            resetContent();
            showActivation();
          });
    }
  }

  private void checkBuilds() {
    if (!PreviewChannel.isEnrolled(this)) {
      PreviewChannel.enroll(this);
    }
    resetContent();
    title(R.string.preview_title);
    text(R.string.preview_checking);
    PreviewChannel.check(
        this,
        (listing, error) ->
            runOnUiThread(
                () -> {
                  if (isFinishing() || isDestroyed()) {
                    return;
                  }
                  if (error != null || listing == null) {
                    showCheckError();
                    return;
                  }
                  requestNotificationPermissionAfterGrant();
                  showBuilds(listing);
                }),
        true);
  }

  private void showCheckError() {
    resetContent();
    title(R.string.preview_title);
    text(R.string.preview_check_failed);
    // A failed or superseded poll is never treated as a successful empty listing.
    button(R.string.preview_check_again, this::checkBuilds);
    if (PreviewChannel.isEnrolled(this)) {
      button(
          R.string.preview_unlink,
          () -> {
            PreviewChannel.unlink(this);
            finish();
          });
    }
  }

  private void showBuilds(PreviewChannel.Listing listing) {
    resetContent();
    title(R.string.preview_title);
    if (!PreviewChannel.isAuthorized(this)) {
      text(R.string.preview_check_failed);
      button(R.string.preview_check_again, this::checkBuilds);
      return;
    }
    SearchView search = new SearchView(this);
    search.setIconifiedByDefault(false);
    search.setQueryHint(getString(R.string.preview_search));
    content.addView(search);
    RadioGroup filters = new RadioGroup(this);
    filters.setOrientation(LinearLayout.HORIZONTAL);
    RadioButton all = filter(filters, R.string.preview_all);
    RadioButton branches = filter(filters, R.string.preview_branches);
    RadioButton releases = filter(filters, R.string.preview_releases);
    all.setChecked(true);
    content.addView(filters);

    java.util.List<PreviewChannel.Build> builds = new java.util.ArrayList<>(listing.builds);
    if (listing.stable != null) builds.add(listing.stable);
    builds.sort(java.util.Comparator.comparing(build -> !build.sha256.equals(selectedSha)));
    java.util.List<LinearLayout> rows = new java.util.ArrayList<>();
    for (PreviewChannel.Build build : builds) rows.add(buildRow(build));
    TextView empty = text(R.string.preview_no_builds);
    Runnable applyFilters = () -> {
      String query = search.getQuery().toString().trim().toLowerCase(java.util.Locale.ROOT);
      boolean found = false;
      for (int i = 0; i < builds.size(); i++) {
        PreviewChannel.Build build = builds.get(i);
        LinearLayout row = rows.get(i);
        String label = buildLabel(build);
        boolean matches = (all.isChecked() || (build.stable ? releases : branches).isChecked())
            && (label + " " + build.head + " " + build.summary)
                .toLowerCase(java.util.Locale.ROOT).contains(query);
        row.setVisibility(matches ? View.VISIBLE : View.GONE);
        found |= matches;
      }
      empty.setVisibility(found ? View.GONE : View.VISIBLE);
    };
    filters.setOnCheckedChangeListener((group, id) -> applyFilters.run());
    search.setOnQueryTextListener(new SearchView.OnQueryTextListener() {
      @Override
      public boolean onQueryTextSubmit(String query) {
        search.clearFocus();
        return true;
      }

      @Override
      public boolean onQueryTextChange(String query) {
        applyFilters.run();
        return true;
      }
    });
    applyFilters.run();
    button(R.string.preview_check_again, this::checkBuilds);
    button(
        R.string.preview_unlink,
        () -> {
          PreviewChannel.unlink(this);
          finish();
        });
  }

  private void requestNotificationPermissionAfterGrant() {
    if (Build.VERSION.SDK_INT < 33 || !PreviewChannel.isAuthorized(this)) {
      return;
    }
    if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        && !PreviewChannel.wasNotificationPermissionRequested(this)) {
      PreviewChannel.markNotificationPermissionRequested(this);
      requestPermissions(
          new String[] {Manifest.permission.POST_NOTIFICATIONS}, NOTIFICATION_PERMISSION_REQUEST);
    }
  }

  private RadioButton filter(RadioGroup group, int label) {
    RadioButton option = new RadioButton(this);
    option.setId(View.generateViewId());
    option.setText(label);
    group.addView(option);
    return option;
  }

  private String buildLabel(PreviewChannel.Build build) {
    return build.stable ? getString(R.string.preview_stable, build.title)
        : getString(R.string.preview_build, build.pr, build.key, build.title);
  }

  private LinearLayout buildRow(PreviewChannel.Build build) {
    LinearLayout row = new LinearLayout(this);
    row.setOrientation(LinearLayout.VERTICAL);
    content.addView(row);
    Button header = new Button(this);
    header.setAllCaps(false);
    header.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
    boolean installed = PreviewChannel.isInstalled(this, build);
    String label = buildLabel(build)
        + (installed ? " · " + getString(R.string.preview_currently_installed) : "");
    header.setText(label + "  ▾");
    if (installed || build.stable) {
      header.setBackgroundTintList(android.content.res.ColorStateList.valueOf(0xff216643));
      header.setTextColor(android.graphics.Color.WHITE);
    }
    row.addView(header);
    LinearLayout details = new LinearLayout(this);
    details.setOrientation(LinearLayout.VERTICAL);
    details.setVisibility(View.GONE);
    row.addView(details);
    TextView description = new TextView(this);
    description.setTextSize(16);
    description.setText(build.stable ? getString(R.string.preview_stable_note)
        : getString(R.string.preview_summary, build.summary, build.head.substring(0, 7),
            DateFormat.getDateTimeInstance().format(new Date(build.expiresAt))));
    details.addView(description);
    Button install = new Button(this);
    install.setText(R.string.preview_install);
    install.setOnClickListener(view -> install(build));
    details.addView(install);
    Button collapse = new Button(this);
    collapse.setText(R.string.preview_collapse);
    collapse.setOnClickListener(view -> header.performClick());
    details.addView(collapse);
    header.setOnClickListener(view -> {
      boolean expand = details.getVisibility() == View.GONE;
      details.setVisibility(expand ? View.VISIBLE : View.GONE);
      header.setText(label + (expand ? "  ▴" : "  ▾"));
    });
    return row;
  }

  private void install(PreviewChannel.Build build) {
    if (download != null || installerPending || isFinishing()) return;

    PreviewChannel.Download request = new PreviewChannel.Download();
    download = request;
    ProgressBar bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
    bar.setIndeterminate(true);
    downloadControls.addView(bar);
    TextView status = new TextView(this);
    status.setText(R.string.preview_downloading);
    downloadControls.addView(status);
    PreviewChannel.Progress progress = (bytes, size) -> runOnUiThread(() -> {
      if (download != request) return;
      String received = android.text.format.Formatter.formatFileSize(this, bytes);
      if (size > 0) {
        int percent = (int) Math.min(100, bytes * 100 / size);
        bar.setIndeterminate(false);
        bar.setProgress(percent);
        status.setText(getString(R.string.preview_progress, percent, received,
            android.text.format.Formatter.formatFileSize(this, size)));
      } else {
        status.setText(received);
      }
    });
    Button cancel = new Button(this);
    cancel.setText(R.string.preview_cancel);
    cancel.setOnClickListener(view -> cancelDownload(request));
    downloadControls.addView(cancel);

    new Thread(
            () -> {
              try {
                File apk = PreviewChannel.download(this, build, request, progress);
                runOnUiThread(() -> finishDownload(request, build, apk));
              } catch (Exception error) {
                runOnUiThread(() -> finishDownload(request, build, null));
              }
            },
            "salut-preview-download")
        .start();
  }

  private void resetContent() {
    content.removeAllViews();
  }

  private void clearDownloadControls() {
    downloadControls.removeAllViews();
    download = null;
  }

  private void cancelDownload(PreviewChannel.Download request) {
    if (request != download) return;
    clearDownloadControls();
    request.cancel(this);
  }

  private void finishDownload(
      PreviewChannel.Download request, PreviewChannel.Build build, @Nullable File apk) {
    if (request != download) return;
    clearDownloadControls();
    if (isFinishing() || isDestroyed() || !PreviewChannel.isEnrolled(this)) {
      request.cancel(this);
      return;
    }
    if (apk == null) {
      android.widget.Toast.makeText(
              this, R.string.preview_install_failed, android.widget.Toast.LENGTH_SHORT)
          .show();
    } else if (request.claim(this)) {
      openInstaller(apk, build.sha256);
    } else {
      request.cancel(this);
    }
  }

  private void showPendingInstaller(String sha256) {
    resetContent();
    title(R.string.preview_title);
    text(R.string.preview_pending_install);
    File apk = PreviewChannel.cachedApk(this, sha256);
    if (apk != null) {
      button(R.string.preview_resume_install, () -> openInstaller(apk, sha256));
    } else {
      text(R.string.preview_pending_apk_missing);
    }
    button(
        R.string.preview_cancel_pending,
        () -> {
          PreviewChannel.completeInstaller(this);
          if (PreviewChannel.isEnrolled(this)) {
            checkBuilds();
          } else {
            finish();
          }
        });
  }

  private void openInstaller(File apk, String sha256) {
    Uri uri = FileHelpers.getFileUri(this, apk);
    if (uri == null) {
      showPendingInstaller(sha256);
      return;
    }

    PreviewChannel.markInstallerPending(this, sha256);
    installerPending = true;
    Intent installer =
        new Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
    try {
      String installerPackage = AppUpdates.systemInstaller(getPackageManager(), installer);
      if (installerPackage != null) {
        installer.setPackage(installerPackage);
      }
      startActivityForResult(installer, INSTALL_REQUEST);
    } catch (RuntimeException error) {
      installerPending = false;
      showPendingInstaller(sha256);
    }
  }

  @Override
  protected void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
    super.onActivityResult(requestCode, resultCode, data);
    if (requestCode == INSTALL_REQUEST) {
      installerPending = false;
      PreviewChannel.completeInstaller(this);
      if (PreviewChannel.isEnrolled(this)) {
        checkBuilds();
      } else {
        finish();
      }
    }
  }

  @Override
  protected boolean isBackStackScreen() {
    return false;
  }

  @Override
  protected void onDestroy() {
    if (download != null) cancelDownload(download);
    super.onDestroy();
  }

  private void title(int resource) {
    screenTitle.setText(resource);
  }

  private TextView text(int resource) {
    return text(getString(resource));
  }

  private TextView text(String value) {
    TextView view = new TextView(this);
    view.setText(value);
    view.setTextSize(16);
    view.setPadding(0, 8, 0, 8);
    content.addView(view);
    return view;
  }

  private Button button(int resource, Runnable action) {
    Button button = new Button(this);
    button.setText(resource);
    button.setOnClickListener(view -> action.run());
    content.addView(button);
    return button;
  }
}
