package com.newtube.mobile.preview;

import android.content.Context;
import androidx.annotation.NonNull;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

/** Periodic authenticated preview poll; no request is scheduled until explicit enrollment. */
public final class PreviewPollWorker extends Worker {
  public PreviewPollWorker(@NonNull Context context, @NonNull WorkerParameters parameters) {
    super(context, parameters);
  }

  @NonNull
  @Override
  public Result doWork() {
    Context context = getApplicationContext();
    if (!PreviewChannel.isEnrolled(context)) return Result.success();
    try {
      PreviewChannel.fetchListing(context);
      return Result.success();
    } catch (Exception error) {
      // A 401/403 clears enrollment and cancels this unique work; never retry that revoked token.
      return PreviewChannel.isEnrolled(context) ? Result.retry() : Result.success();
    }
  }
}
