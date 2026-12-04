package com.liskovsoft.mediaserviceinterfaces.data;

import java.text.ParsePosition;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Lifecycle and wall-clock timestamps reported by YouTube's player response. */
public record LiveBroadcast(State state, long startTimeMs, long endTimeMs) {
    public enum State { UNKNOWN, UPCOMING, LIVE, ENDED }

    public static final LiveBroadcast UNKNOWN = new LiveBroadcast(State.UNKNOWN, 0, 0);

    public static LiveBroadcast fromPlayer(String start, String end, Boolean liveNow,
                                          Boolean live, boolean liveContent, boolean postLiveDvr, boolean upcoming,
                                          String playabilityStatus) {
        long startMs = parseTimestamp(start);
        long endMs = parseTimestamp(end);
        long now = System.currentTimeMillis();
        State state;
        if (endMs > 0 && endMs <= now) {
            state = State.ENDED;
        } else if (upcoming || startMs > now) {
            state = State.UPCOMING;
        } else if (postLiveDvr) {
            state = State.ENDED;
        } else if ("LIVE_STREAM_OFFLINE".equals(playabilityStatus)) {
            state = State.UNKNOWN;
        } else if (Boolean.TRUE.equals(liveNow) || (liveNow == null && Boolean.TRUE.equals(live))) {
            state = State.LIVE;
        } else if ("OK".equals(playabilityStatus)
                && (Boolean.FALSE.equals(liveNow) || Boolean.FALSE.equals(live))
                && (liveContent || startMs > 0)) {
            state = State.ENDED;
        } else {
            state = State.UNKNOWN;
        }
        return new LiveBroadcast(state, startMs, endMs <= now ? endMs : 0);
    }

    private static long parseTimestamp(String value) {
        if (value == null) return 0;
        // Accept an ISO timestamp with an explicit zone, including fractional seconds.
        value = value.replaceFirst("\\.\\d+(?=[Z+-])", "");
        SimpleDateFormat format = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX", Locale.US);
        format.setLenient(false);
        ParsePosition position = new ParsePosition(0);
        Date time = format.parse(value, position);
        return time != null && position.getIndex() == value.length() ? time.getTime() : 0;
    }
}
