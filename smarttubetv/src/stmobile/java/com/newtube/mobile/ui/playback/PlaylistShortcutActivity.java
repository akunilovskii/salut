package com.newtube.mobile.ui.playback;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;

import com.liskovsoft.smartyoutubetv2.tv.R;

/** Isolate the launcher's task flags from the existing player and navigation stack. */
public final class PlaylistShortcutActivity extends Activity {
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        Intent request = getIntent();
        if (PlaylistShortcut.ACTION.equals(request.getAction()) && state == null) {
            String id = request.getStringExtra("id");
            if (PlaylistShortcut.lookup(PlaylistShortcut.store(this), id, PlaylistShortcut.currentAccount()) != null) {
                startActivity(new Intent(this, MobilePlaybackActivity.class).setAction(PlaylistShortcut.ACTION)
                        .putExtra("id", id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP
                                | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT | Intent.FLAG_ACTIVITY_NO_ANIMATION));
            } else {
                PlaylistShortcut.feedback(this, R.string.mobile_pin_account);
            }
        }
        finish();
    }
}
