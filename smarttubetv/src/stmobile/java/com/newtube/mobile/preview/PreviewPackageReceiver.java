package com.newtube.mobile.preview;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** The installer has finished reading an APK by the time Android reports replacement. */
public final class PreviewPackageReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        if (Intent.ACTION_MY_PACKAGE_REPLACED.equals(intent.getAction())) {
            PreviewChannel.deletePrivateApks(context);
        }
    }
}
