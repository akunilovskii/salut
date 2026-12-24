package com.newtube.mobile.ui.channel;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import com.newtube.mobile.ui.common.MobileActivity;

/** The native channel feed only renders media cards. Keep YouTube's posts page intact. */
public final class ChannelPostsActivity extends MobileActivity {
    private WebView page;

    public static void open(Context context, Uri posts) {
        Intent intent = new Intent(context, ChannelPostsActivity.class).setData(posts);
        if (!(context instanceof android.app.Activity)) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        }
        context.startActivity(intent);
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        page = new WebView(this);
        page.setWebViewClient(new WebViewClient());
        page.getSettings().setAllowFileAccess(false);
        page.getSettings().setAllowContentAccess(false);
        page.getSettings().setDomStorageEnabled(true);
        page.getSettings().setJavaScriptEnabled(true);
        setContentView(page);
        installContentInsets();
        if (state == null || page.restoreState(state) == null) {
            page.loadUrl(getIntent().getDataString());
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        page.saveState(state);
        super.onSaveInstanceState(state);
    }

    @Override
    protected void onDestroy() {
        ((android.view.ViewGroup) page.getParent()).removeView(page);
        page.destroy();
        super.onDestroy();
    }
}
