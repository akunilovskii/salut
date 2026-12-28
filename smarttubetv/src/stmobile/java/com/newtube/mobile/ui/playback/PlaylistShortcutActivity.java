package com.newtube.mobile.ui.playback;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.WindowManager;

import com.liskovsoft.sharedutils.locale.LocaleContextWrapper;
import com.liskovsoft.sharedutils.locale.LocaleUpdater;
import com.liskovsoft.sharedutils.prefs.GlobalPreferences;
import com.liskovsoft.smartyoutubetv2.tv.R;
import com.liskovsoft.youtubeapi.service.YouTubeSignInService;

import java.util.concurrent.TimeUnit;

import io.reactivex.rxjava3.android.schedulers.AndroidSchedulers;
import io.reactivex.rxjava3.disposables.Disposable;

/** Isolate the launcher's task flags from the existing player and navigation stack. */
public final class PlaylistShortcutActivity extends Activity {
    private String mId;
    private String mPlaylist;
    private Disposable mRestore;

    @Override protected void attachBaseContext(Context context) {
        // This entry bypasses MotherActivity and SplashPresenter on a cold launch.
        GlobalPreferences.instance(context);
        super.attachBaseContext(LocaleContextWrapper.wrap(context, LocaleUpdater.getSavedLocale(context), null));
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        WindowManager.LayoutParams attributes = getWindow().getAttributes();
        attributes.alpha = 0f;
        getWindow().setAttributes(attributes);
        Intent request = getIntent();
        if (state != null || !PlaylistShortcut.ACTION.equals(request.getAction())) {
            finish();
            return;
        }
        mId = request.getStringExtra("id");
        mPlaylist = PlaylistShortcut.store(this).getString("list/" + mId, null);
        if (TextUtils.isEmpty(mId) || TextUtils.isEmpty(mPlaylist)) {
            PlaylistShortcut.feedback(this, R.string.mobile_pin_error);
            finish();
        }
    }

    @Override protected void onResume() {
        super.onResume();
        if (isFinishing()) return;
        mRestore = YouTubeSignInService.instance().accountsRestored()
                .timeout(10, TimeUnit.SECONDS)
                .observeOn(AndroidSchedulers.mainThread())
                .subscribe(this::dispatch, error -> {
                    PlaylistShortcut.feedback(this, R.string.mobile_pin_error);
                    finish();
                });
    }

    private void dispatch() {
        if (isFinishing()) return;
        var prefs = PlaylistShortcut.store(this);
        PlaylistShortcut source = PlaylistShortcut.lookup(prefs, mId, PlaylistShortcut.currentAccount());
        if (source == null) {
            PlaylistShortcut.feedback(this, PlaylistShortcut.lookupError(prefs, mId));
        } else if (!mPlaylist.equals(source.playlist)) {
            PlaylistShortcut.feedback(this, R.string.mobile_pin_error);
        } else {
            startActivity(new Intent(this, MobilePlaybackActivity.class).setAction(PlaylistShortcut.ACTION)
                    .putExtra("id", mId).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP
                            | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT | Intent.FLAG_ACTIVITY_NO_ANIMATION));
        }
        finish();
    }

    @Override protected void onPause() {
        if (mRestore != null) mRestore.dispose();
        if (!isFinishing()) finish();
        super.onPause();
    }
}
