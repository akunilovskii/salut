package com.newtube.mobile.ui.playback;

import android.content.res.Resources;

import java.text.DateFormat;
import java.text.ParsePosition;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;
import java.util.regex.Pattern;
import java.text.SimpleDateFormat;

import com.liskovsoft.mediaserviceinterfaces.data.LiveBroadcast;
import com.liskovsoft.smartyoutubetv2.tv.R;

final class WatchLiveStatus {
    private static final Pattern ARCHIVE_DATE_LABEL = Pattern.compile(
            "^(?:streamed live(?: on)?|трансляция состоялась|трансляция завершилась|прямой эфир состоялся)[\\s:：]+",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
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
                    String date = calendarDate(resources, new Date(end), false);
                    yield approximate ? "≈" + date : date;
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
            return prefix + calendarDate(resources, new Date(end), true);
        }
        if (elapsed < 60_000) return format(resources, broadcast, now);
        int minutes = (int) (elapsed / 60_000);
        String count = minutes >= 60
                ? resources.getString(R.string.mobile_watch_stream_compact_hours, minutes / 60)
                : resources.getString(R.string.mobile_watch_stream_compact_minutes, minutes);
        return prefix + count + "\n" + resources.getString(R.string.mobile_watch_stream_ago);
    }

    static Date oldArchiveDate(Resources resources, String label, long now) {
        if (label == null) return null;
        var prefix = ARCHIVE_DATE_LABEL.matcher(label.trim());
        if (!prefix.find()) return null;
        String value = prefix.replaceFirst("").trim();
        // A day-level label cannot establish an exact time or prove that yesterday was 24 hours ago.
        Calendar yesterday = Calendar.getInstance();
        yesterday.setTimeInMillis(now);
        yesterday.add(Calendar.DATE, -1);
        yesterday.set(Calendar.HOUR_OF_DAY, 0);
        yesterday.set(Calendar.MINUTE, 0);
        yesterday.set(Calendar.SECOND, 0);
        yesterday.set(Calendar.MILLISECOND, 0);
        Date date = parseCalendarDate(resources, value);
        return date != null && date.before(yesterday.getTime()) ? date : null;
    }

    static String uploadDetailsDate(Resources resources, String source) {
        if (source == null) return null;
        String value = source.replaceFirst("(?i)^(?:published|premiered)\\s+(?:on\\s+)?", "").trim();
        Date date = parseCalendarDate(resources, value);
        if (date == null) return source;
        Locale locale = resources.getConfiguration().getLocales().get(0);
        String monthDay = android.text.format.DateFormat.getBestDateTimePattern(locale, "MMMd");
        String year = android.text.format.DateFormat.getBestDateTimePattern(locale, "y");
        return new SimpleDateFormat(year, locale).format(date) + "\n"
                + new SimpleDateFormat(monthDay, locale).format(date);
    }

    private static Date parseCalendarDate(Resources resources, String value) {
        Locale locale = resources.getConfiguration().getLocales().get(0);
        for (Locale candidate : new Locale[] {locale, Locale.US, Locale.forLanguageTag("ru")}) {
            String pattern = android.text.format.DateFormat.getBestDateTimePattern(candidate, "yMMMd");
            for (DateFormat format : new DateFormat[] {
                    new SimpleDateFormat(pattern, candidate), DateFormat.getDateInstance(DateFormat.LONG, candidate),
                    new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT)}) {
                format.setLenient(false);
                ParsePosition position = new ParsePosition(0);
                Date date = format.parse(value, position);
                if (date != null && position.getIndex() == value.length()) {
                    return date;
                }
            }
        }
        return null;
    }

    static String calendarDate(Resources resources, Date date, boolean stacked) {
        Locale locale = resources.getConfiguration().getLocales().get(0);
        if (!stacked) return DateFormat.getDateInstance(DateFormat.MEDIUM, locale).format(date);
        String monthDay = android.text.format.DateFormat.getBestDateTimePattern(locale, "MMMd");
        String year = android.text.format.DateFormat.getBestDateTimePattern(locale, "y");
        return new SimpleDateFormat(monthDay, locale).format(date) + "\n"
                + new SimpleDateFormat(year, locale).format(date);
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
        if (incoming.state() == LiveBroadcast.State.ENDED && incoming.endTimeMs() == 0 && archived == 0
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
