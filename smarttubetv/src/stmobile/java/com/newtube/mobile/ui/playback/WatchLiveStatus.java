package com.newtube.mobile.ui.playback;

import android.content.res.Resources;

import java.text.DateFormat;
import java.util.Date;
import java.util.Locale;
import java.text.SimpleDateFormat;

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
                long end = broadcast.displayEndTimeMs(now);
                if (end <= 0 || end > now) yield resources.getString(R.string.mobile_watch_stream_ended);
                boolean approximate = broadcast.endTimeMs() == 0;
                long elapsed = now - end;
                if (elapsed >= 24 * 60 * 60_000L) {
                    String date = DateFormat.getDateInstance(DateFormat.MEDIUM,
                            resources.getConfiguration().getLocales().get(0)).format(new Date(end));
                    yield resources.getString(approximate ? R.string.mobile_watch_stream_ended_date_approx
                            : R.string.mobile_watch_stream_ended_date, date);
                }
                if (elapsed < 60_000) yield resources.getString(approximate
                        ? R.string.mobile_watch_stream_just_ended_approx : R.string.mobile_watch_stream_just_ended);
                yield resources.getString(approximate ? R.string.mobile_watch_stream_ended_ago_approx
                        : R.string.mobile_watch_stream_ended_ago, duration(resources, elapsed, false));
            }
            case UPCOMING, UNKNOWN -> null;
        };
    }

    static String detailsDate(Resources resources, LiveBroadcast broadcast, long now) {
        long end = broadcast.displayEndTimeMs(now);
        if (end == 0) return format(resources, broadcast, now);
        boolean approximate = broadcast.endTimeMs() == 0;
        String prefix = approximate ? "≈" : "";
        long elapsed = now - end;
        if (elapsed >= 24 * 60 * 60_000L) {
            Locale locale = resources.getConfiguration().getLocales().get(0);
            Date date = new Date(end);
            String pattern = android.text.format.DateFormat.getBestDateTimePattern(locale, "MMMd");
            String yearPattern = android.text.format.DateFormat.getBestDateTimePattern(locale, "y");
            return prefix + new SimpleDateFormat(pattern, locale).format(date) + "\n"
                    + new SimpleDateFormat(yearPattern, locale).format(date);
        }
        if (elapsed < 60_000) return format(resources, broadcast, now);
        int minutes = (int) (elapsed / 60_000);
        String count = minutes >= 60
                ? resources.getString(R.string.mobile_watch_stream_compact_hours, minutes / 60)
                : resources.getString(R.string.mobile_watch_stream_compact_minutes, minutes);
        return prefix + count + "\n" + resources.getString(R.string.mobile_watch_stream_ago);
    }

    static LiveBroadcast merge(LiveBroadcast previous, LiveBroadcast incoming) {
        if (incoming.state() == LiveBroadcast.State.UNKNOWN) {
            if (incoming.archivedDurationMs() == 0 || previous.state() == LiveBroadcast.State.LIVE
                    || previous.state() == LiveBroadcast.State.UPCOMING || previous.endTimeMs() > 0) return previous;
            return new LiveBroadcast(previous.state(), incoming.startTimeMs(), 0, incoming.archivedDurationMs());
        }
        if (previous.state() == LiveBroadcast.State.ENDED
                && (incoming.state() != LiveBroadcast.State.ENDED || previous.endTimeMs() > 0)) return previous;
        if (previous.state() == LiveBroadcast.State.LIVE && incoming.state() == LiveBroadcast.State.UPCOMING) return previous;
        long start = incoming.startTimeMs();
        long archived = incoming.archivedDurationMs();
        if (start <= 0 && previous.state() == LiveBroadcast.State.LIVE) start = previous.startTimeMs();
        if (incoming.state() == LiveBroadcast.State.ENDED && archived == 0
                && previous.archivedDurationMs() > 0 && (start == 0 || start == previous.startTimeMs())) {
            start = previous.startTimeMs();
            archived = previous.archivedDurationMs();
        }
        return new LiveBroadcast(incoming.state(), start, incoming.endTimeMs(), archived);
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
