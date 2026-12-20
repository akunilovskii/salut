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

import org.json.JSONObject;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;

final class PreviewNotifications {
    private static final String CHANNEL="salut_preview_updates";
    private PreviewNotifications(){}
    static boolean wasNotified(Context c,String value){try(FileInputStream in=new FileInputStream(new File(c.getNoBackupFilesDir(),"salut-preview-notice"))){byte[] b=new byte[8192];int n=in.read(b);String text=new String(b,0,n,StandardCharsets.US_ASCII);for(String line:text.split("\\n"))if(line.equals(value))return true;}catch(Exception ignored){}return false;}
    static void markNotified(Context c,String value){try(FileOutputStream out=new FileOutputStream(new File(c.getNoBackupFilesDir(),"salut-preview-notice"),true)){out.write((value+"\n").getBytes(StandardCharsets.US_ASCII));}catch(Exception ignored){}}
    static void clear(Context c){NotificationManager nm=(NotificationManager)c.getSystemService(Context.NOTIFICATION_SERVICE);if(nm!=null)nm.cancel(9041);new File(c.getNoBackupFilesDir(),"salut-preview-notice").delete();}
    static boolean post(Context c,PreviewChannel.Build b){
        NotificationManager nm=(NotificationManager)c.getSystemService(Context.NOTIFICATION_SERVICE);if(nm==null||!NotificationManagerCompat.from(c).areNotificationsEnabled())return false;
        if(Build.VERSION.SDK_INT>=26)nm.createNotificationChannel(new NotificationChannel(CHANNEL,c.getString(R.string.preview_notification_channel),NotificationManager.IMPORTANCE_DEFAULT));
        Intent intent=PreviewActivity.intent(c,false,b.sha256);PendingIntent tap=PendingIntent.getActivity(c,0,intent,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
        nm.notify(9041,new NotificationCompat.Builder(c,CHANNEL).setSmallIcon(R.drawable.ic_mobile_update).setContentTitle(c.getString(R.string.preview_notification_title)).setContentText(b.key+" · "+b.title).setContentIntent(tap).setAutoCancel(true).addAction(0,c.getString(R.string.preview_notification_open),tap).build());
        return true;
    }
}
