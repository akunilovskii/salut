package com.newtube.mobile.preview;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.core.app.NotificationCompat;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

import com.liskovsoft.smartyoutubetv2.tv.R;
import com.newtube.mobile.ui.preview.PreviewActivity;

/** Periodic authenticated preview poll; no request is scheduled until explicit enrollment. */
public final class PreviewPollWorker extends Worker {
    private static final String CHANNEL="salut_preview_updates";
    public PreviewPollWorker(@NonNull Context context,@NonNull WorkerParameters params){super(context,params);}
    @NonNull @Override public Result doWork(){
        Context c=getApplicationContext();if(!PreviewChannel.isEnrolled(c))return Result.success();
        try {
            PreviewChannel.Listing listing=PreviewChannel.fetchListing(c);
            String shown=listing.builds.isEmpty()?null:listing.builds.get(0).sha256;
            if(shown!=null){
                if(!PreviewNotifications.wasNotified(c,shown)&&PreviewNotifications.post(c,listing.builds.get(0)))PreviewNotifications.markNotified(c,shown);
            }
            return Result.success();
        }catch(Exception e){return Result.retry();}
    }
}
