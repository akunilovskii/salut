package com.liskovsoft.smartyoutubetv2.common.app.models.playback.controllers;

/** One pause per interval, measured with the caller's monotonic clock. */
final class SleepTimer {
    private long mStartedAtMs;
    private boolean mExpired;

    boolean restart(long nowMs) {
        boolean hadExpired = mExpired;
        mStartedAtMs = nowMs;
        mExpired = false;
        return hadExpired;
    }

    boolean expireIfDue(long nowMs, float hours) {
        if (mExpired || hours <= 0 || nowMs - mStartedAtMs < Math.round(hours * 3_600_000f)) {
            return false;
        }
        mExpired = true;
        return true;
    }
}
