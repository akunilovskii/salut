package com.newtube.mobile.ui.playback;

import android.content.res.Resources;

import com.liskovsoft.mediaserviceinterfaces.data.LiveBroadcast;
import com.liskovsoft.smartyoutubetv2.tv.R;

final class WatchLiveStatus {
    private WatchLiveStatus() {}

    static String format(Resources resources, LiveBroadcast broadcast, long now) {
        return switch (broadcast.state()) {
            case LIVE -> {
                long start = broadcast.startTimeMs();
                if (start > now) yield null;
                if (start <= 0 || now - start < 60_000) yield resources.getString(R.string.mobile_watch_stream_live);
                yield resources.getString(R.string.mobile_watch_stream_for, duration(resources, now - start, true));
            }
            case ENDED -> {
                long end = broadcast.endTimeMs();
                if (end <= 0 || end > now) yield resources.getString(R.string.mobile_watch_stream_ended);
                if (now - end < 60_000) yield resources.getString(R.string.mobile_watch_stream_just_ended);
                yield resources.getString(R.string.mobile_watch_stream_ended_ago, duration(resources, now - end, false));
            }
            case UPCOMING, UNKNOWN -> null;
        };
    }

    static LiveBroadcast merge(LiveBroadcast previous, LiveBroadcast incoming) {
        if (incoming.state() == LiveBroadcast.State.UNKNOWN) return previous;
        if (previous.state() == LiveBroadcast.State.ENDED
                && (incoming.state() != LiveBroadcast.State.ENDED || previous.endTimeMs() > 0)) return previous;
        if (previous.state() == LiveBroadcast.State.LIVE && incoming.state() == LiveBroadcast.State.UPCOMING) return previous;
        long start = incoming.startTimeMs();
        if (start <= 0 && previous.state() == LiveBroadcast.State.LIVE) start = previous.startTimeMs();
        return new LiveBroadcast(incoming.state(), start, incoming.endTimeMs());
    }

    private static String duration(Resources resources, long elapsed, boolean compact) {
        int minutes = (int) Math.min(Integer.MAX_VALUE, elapsed / 60_000);
        int hours = minutes / 60;
        int remainder = minutes % 60;
        int hoursId = compact ? R.plurals.mobile_watch_stream_hours_short : R.plurals.mobile_watch_stream_hours;
        int minutesId = compact ? R.plurals.mobile_watch_stream_minutes_short : R.plurals.mobile_watch_stream_minutes;
        if (hours == 0) return resources.getQuantityString(minutesId, remainder, remainder);
        String hoursText = resources.getQuantityString(hoursId, hours, hours);
        if (remainder == 0) return hoursText;
        String minutesText = resources.getQuantityString(minutesId, remainder, remainder);
        return resources.getString(R.string.mobile_watch_stream_duration, hoursText, minutesText);
    }
}
