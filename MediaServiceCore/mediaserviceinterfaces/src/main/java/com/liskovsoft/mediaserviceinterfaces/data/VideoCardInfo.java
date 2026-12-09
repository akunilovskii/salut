package com.liskovsoft.mediaserviceinterfaces.data;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The original, localized fields of a feed video, before they become a single subtitle. */
public final class VideoCardInfo {
    private static final String SPACE = "[\\p{Z}\\s\\p{Cf}]";
    private static final String DIGIT = "\\p{Nd}";
    private static final String NUMBER = "(?:" + DIGIT + "+|" + DIGIT + "{1,3}"
            + "(?:[.,'’\\u066C\\u00A0\\u202F ]" + DIGIT + "{3})+)"
            + "(?:[.,\\u066B]" + DIGIT + "{1,2})?";
    private static final String SCALE = "[KMBT]|thousand|million|billion|Tr|N|тыс\\.?|млн\\.?|млрд\\.?|"
            + "tys\\.?|mln|mil|mi|Mio\\.?|Mrd\\.?|ألف|مليون|مليار|हज़ार|लाख|करोड़|[万萬亿億만억천]";
    private static final String MAGNITUDE = NUMBER + "(?:" + SPACE + "?(?:" + SCALE + "))?";
    private static final Pattern BARE_COUNT = Pattern.compile(MAGNITUDE);
    private static final Pattern COUNT = Pattern.compile(SPACE + "*(" + MAGNITUDE + ")"
                    + "(?:[\\p{Z}\\s\\p{Cf}]+(?:views?|просмотр(?:ов|а)?|перегляд(?:ів|и)?|lượt xem|"
                    + "vistas?|visualiza(?:ção|ções)|vues?|Aufruf(?:e)?|wyświetleń|مشاهدة|مشاهدات)"
                    + "|[\\p{Z}\\s\\p{Cf}]*(?:回視聴|次观看|次觀看|조회수|회))"
                    + "[\\p{Z}\\s\\p{Cf}]*",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

    // This renderer uses an NBSP padded with ordinary spaces between columns. A single NBSP
    // inside a localized number (or between a number and its unit) is part of the field.
    private static final Pattern COMPACT_SEPARATOR = Pattern.compile(" +\\u00a0 +");
    private static final Pattern BULLET_SEPARATOR = Pattern.compile(" +[•·] +");
    private static final Pattern AGE = Pattern.compile(
            "(?iu)(?:(?:streamed|premiered) +)?\\p{Nd}+(?:[.,]\\p{Nd}+)? *"
                    + "(?:s|m|h|d|w|mo|y|seconds?|minutes?|hours?|days?|weeks?|months?|years?) +ago");

    public static String compactViewCount(String label) {
        if (label == null) return null;
        Matcher matcher = COUNT.matcher(label);
        return matcher.matches() ? matcher.group(1) : null;
    }

    /** A count without a label is valid only when its source identifies it as views. */
    public static boolean isBareViewCount(String label) {
        return label != null && BARE_COUNT.matcher(label).matches();
    }

    public static boolean hasCompactSeparator(CharSequence text) {
        return text != null && COMPACT_SEPARATOR.matcher(text).find();
    }

    public static boolean isMetadata(String text) {
        return text != null && (compactViewCount(text) != null || AGE.matcher(text.trim()).matches());
    }

    /** Decode the TV renderer's channel, view count and age columns. */
    public static VideoCardInfo fromCompactSubtitle(CharSequence subtitle, boolean live, boolean upcoming) {
        if (subtitle == null) return null;
        String[] fields = COMPACT_SEPARATOR.split(subtitle, -1);
        if (fields.length == 2) {
            return fromTwoColumns(field(fields[0]), field(fields[1]), live, upcoming);
        }
        if (fields.length != 3) return null;
        String name = field(fields[0]);
        String metric = field(fields[1]);
        String details = field(fields[2]);
        if (metric != null && (live || upcoming)) {
            details = joinDetails(metric, details);
            metric = null;
        } else if (metric != null && !isViewColumn(metric)) {
            // The other columns still carry their explicitly positioned fields.
            metric = null;
        }
        return new VideoCardInfo(name, null, metric, null, details);
    }

    private static VideoCardInfo fromTwoColumns(String lead, String tail, boolean live, boolean upcoming) {
        if (tail == null) return null;
        boolean leadingCount = isViewColumn(lead);
        String name = lead == null || leadingCount || isMetadata(lead) || isStatus(lead)
                || lead.matches("\\p{Nd}[\\p{Nd}\\p{P}\\p{Z}]*") ? null : lead;
        if (AGE.matcher(tail).matches()) {
            return new VideoCardInfo(name, null, !live && !upcoming && leadingCount ? lead : null,
                    null, live && isStatus(lead) ? joinDetails(lead, tail) : tail);
        }
        if ((live || upcoming) && isStatus(tail)) {
            return new VideoCardInfo(name, null, null, null, tail);
        }
        if (!live && !upcoming && name != null && isViewColumn(tail)) {
            return new VideoCardInfo(name, null, tail, null, null);
        }
        // A channel with a second metadata column can carry a localized age or status.
        return name == null ? null : new VideoCardInfo(name, null, null, null, tail);
    }

    /** Recover only recognizable fields from older saved subtitle text. */
    public static VideoCardInfo fromSavedSubtitle(CharSequence subtitle, String author, boolean live, boolean upcoming) {
        VideoCardInfo compact = fromCompactSubtitle(subtitle, live, upcoming);
        if (compact != null || subtitle == null) return compact;
        String[] fields = BULLET_SEPARATOR.split(subtitle);
        if (!live && !upcoming && (fields.length == 2 || fields.length == 3)
                && compactViewCount(field(fields[1])) != null) {
            String byline = field(fields[0]);
            if (byline != null && !isMetadata(byline) && !hasCompactSeparator(byline)) {
                return new VideoCardInfo(byline, null, field(fields[1]), null,
                        fields.length == 3 ? field(fields[2]) : null);
            }
        }
        String count = null;
        String details = null;
        for (String raw : fields) {
            String part = field(raw);
            if (part == null || part.equals(author) || hasCompactSeparator(part)) continue;
            if (!live && !upcoming && compactViewCount(part) != null) {
                count = part;
            } else {
                details = joinDetails(details, part);
            }
        }
        return new VideoCardInfo(null, null, count, null, details);
    }

    private static boolean isViewColumn(String text) {
        return isBareViewCount(text) || compactViewCount(text) != null;
    }

    private static boolean isStatus(String text) {
        return text != null && text.matches("(?iu)(?:\\p{Nd}.* watching(?: now)?|(?:scheduled|premieres?|starts?)(?: .*|$))");
    }

    private static String joinDetails(String left, String right) {
        if (left == null) return right;
        if (right == null) return left;
        return left + " • " + right;
    }

    private static String field(String raw) {
        String value = raw.trim();
        return value.isEmpty() ? null : value;
    }

    public final String channelName;
    public final String channelHandle;
    public final String viewCount;
    public final String spokenViewCount;
    public final CharSequence details;

    public VideoCardInfo(String channelName, String channelHandle, String viewCount,
                         String spokenViewCount, CharSequence details) {
        this.channelName = channelName;
        this.channelHandle = channelHandle;
        this.viewCount = viewCount;
        this.spokenViewCount = spokenViewCount;
        this.details = details;
    }
}
