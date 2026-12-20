package com.newtube.mobile.ui.preview;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.Nullable;

import com.liskovsoft.sharedutils.helpers.FileHelpers;
import com.liskovsoft.smartyoutubetv2.tv.R;
import com.newtube.mobile.preview.PreviewChannel;
import com.newtube.mobile.ui.common.MobileActivity;

import java.io.File;
import java.text.DateFormat;
import java.util.Date;

/** Private preview enrollment screen and explicitly user-driven build installer. */
public final class PreviewActivity extends MobileActivity {
    private static final String EXTRA_SHA="salut.preview.sha256";
    private LinearLayout content;
    private String selectedSha;
    public static Intent intent(Context c,boolean activate){return intent(c,activate,null);}
    public static Intent intent(Context c,boolean activate,String sha){Intent i=new Intent(c,PreviewActivity.class);if(activate)i.setData(Uri.parse("salut-preview://activate"));else if(sha!=null)i.putExtra(EXTRA_SHA,sha);return i;}
    @Override protected void onCreate(@Nullable Bundle state){super.onCreate(state);boolean activation=isActivation(getIntent().getData());selectedSha=getIntent().getData()==null?getIntent().getStringExtra(EXTRA_SHA):null;
        if(!activation&&!PreviewChannel.isEnrolled(this)){finish();return;}
        if(getIntent().getData()!=null&&!activation){finish();return;}
        ScrollView scroll=new ScrollView(this);content=new LinearLayout(this);content.setOrientation(LinearLayout.VERTICAL);int pad=(int)(20*getResources().getDisplayMetrics().density);content.setPadding(pad,pad,pad,pad);scroll.addView(content);setContentView(scroll);
        if(activation)showActivation();else showBuilds(null,null);
    }
    @Override protected void onNewIntent(Intent intent){super.onNewIntent(intent);setIntent(intent);if(isActivation(intent.getData())){selectedSha=null;content.removeAllViews();showActivation();}else if(intent.getData()==null&&PreviewChannel.isEnrolled(this)){selectedSha=intent.getStringExtra(EXTRA_SHA);showBuilds(null,null);}else finish();}
    private boolean isActivation(Uri u){return u!=null&&"salut-preview".equals(u.getScheme())&&"activate".equals(u.getEncodedAuthority())&&(u.getEncodedPath()==null||u.getEncodedPath().isEmpty())&&u.getEncodedQuery()==null&&u.getEncodedFragment()==null;}
    private void showActivation(){title(R.string.preview_title);text(R.string.preview_enroll_explanation);text(getString(R.string.preview_fingerprint,PreviewChannel.fingerprint(this))).setTextIsSelectable(true);
        button(R.string.preview_copy_fingerprint,()->{ClipboardManager m=(ClipboardManager)getSystemService(CLIPBOARD_SERVICE);m.setPrimaryClip(ClipData.newPlainText("Salut device fingerprint",PreviewChannel.fingerprint(this)));});
        button(R.string.preview_check_authorization,()->{if(!PreviewChannel.isEnrolled(this))PreviewChannel.enroll(this);check();});
        if(PreviewChannel.isEnrolled(this))button(R.string.preview_unlink,()->{PreviewChannel.unlink(this);content.removeAllViews();showActivation();});
    }
    private void check(){if(!PreviewChannel.isEnrolled(this))PreviewChannel.enroll(this);content.removeAllViews();title(R.string.preview_title);text(R.string.preview_checking);PreviewChannel.check(this,(listing,error)->runOnUiThread(()->{if(isFinishing())return;if(error!=null){content.removeAllViews();title(R.string.preview_title);text(R.string.preview_check_failed);button(R.string.preview_check_authorization,this::check);}else showBuilds(listing,null);}),true);}
    private void showBuilds(PreviewChannel.Listing listing,Exception error){content.removeAllViews();title(R.string.preview_title);
        if(!PreviewChannel.isEnrolled(this)){text(R.string.preview_not_enrolled);return;}
        if(listing==null){text(R.string.preview_checking);PreviewChannel.check(this,(l,e)->runOnUiThread(()->showBuilds(l,e)),false);return;}
        if(error!=null)text(R.string.preview_check_failed);if(listing.builds.isEmpty())text(R.string.preview_no_builds);
        if(selectedSha!=null)for(PreviewChannel.Build b:listing.builds)if(selectedSha.equals(b.sha256))buildRow(b);
        for(PreviewChannel.Build b:listing.builds)if(!b.sha256.equals(selectedSha))buildRow(b);if(listing.stable!=null)buildRow(listing.stable);
        button(R.string.preview_check_again,()->check());button(R.string.preview_unlink,()->{PreviewChannel.unlink(this);finish();});
    }
    private void buildRow(PreviewChannel.Build b){text(b.stable?getString(R.string.preview_stable,b.title):getString(R.string.preview_build,b.pr,b.key,b.title));if(!b.stable)text(getString(R.string.preview_summary,b.summary,b.head.substring(0,7),DateFormat.getDateTimeInstance().format(new Date(b.expiresAt))));else text(R.string.preview_stable_note);if(PreviewChannel.isInstalled(this,b))text(R.string.preview_currently_installed);button(R.string.preview_install,()->install(b));}
    private void install(PreviewChannel.Build b){content.addView(new android.widget.ProgressBar(this));button(R.string.preview_cancel,PreviewChannel::cancelDownload);new Thread(()->{try{File apk=PreviewChannel.download(this,b);runOnUiThread(()->{android.net.Uri uri=FileHelpers.getFileUri(this,apk);if(uri==null){text(R.string.preview_install_failed);return;}Intent i=new Intent(Intent.ACTION_VIEW).setDataAndType(uri,"application/vnd.android.package-archive").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);startActivity(i);});}catch(Exception e){runOnUiThread(()->{if(!isFinishing())text(R.string.preview_install_failed);});}},"salut-preview-download").start();}
    private void title(int id){TextView v=text(id);v.setTextSize(24);v.setPadding(0,0,0,16);}
    private TextView text(int id){return text(getString(id));}
    private TextView text(String value){TextView v=new TextView(this);v.setText(value);v.setTextSize(16);v.setPadding(0,8,0,8);content.addView(v);return v;}
    private Button button(int id,Runnable action){Button b=new Button(this);b.setText(id);b.setOnClickListener(v->action.run());content.addView(b);return b;}
}
