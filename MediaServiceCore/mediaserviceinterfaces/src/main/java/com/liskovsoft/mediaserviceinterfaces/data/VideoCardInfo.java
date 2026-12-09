package com.liskovsoft.mediaserviceinterfaces.data;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The original, localized fields of a feed video, before they become a single subtitle. */
public final class VideoCardInfo {
    // Only replace a known views label after a complete count, including its magnitude.
    private static final Pattern COUNT = Pattern.compile(
            "[\\p{Z}\\s\\p{Cf}]*([\\p{Nd}]+(?:[.,'’\\u066B\\u066C\\u00A0\\u202F ][\\p{Nd}]+)*"
                    + "(?:[\\p{Z}\\s]?(?:[KMBT]|thousand|million|billion|Tr|N|тыс\\.?|млн\\.?|млрд\\.?|"
                    + "tys\\.?|mln|mil|mi|Mio\\.?|Mrd\\.?|ألف|مليون|مليار|हज़ार|लाख|करोड़|[万萬亿億만억천]))?)"
                    + "([\\p{Z}\\s\\p{Cf}]+(?:views?|просмотр(?:ов|а)?|перегляд(?:ів|и)?|lượt xem|"
                    + "vistas?|visualiza(?:ção|ções)|vues?|Aufruf(?:e)?|wyświetleń|مشاهدة|مشاهدات)"
                    + "|[\\p{Z}\\s\\p{Cf}]*(?:回視聴|次观看|次觀看|조회수|회))?"
                    + "[\\p{Z}\\s\\p{Cf}]*",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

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

    /** A bare display count needs a views label in the provider's accessible text. */
    public static String compactViewCount(String display, String spoken) {
        if (display == null) return null;
        Matcher visible = COUNT.matcher(display);
        if (!visible.matches()) return null;
        if (visible.group(2) != null) return visible.group(1);
        if (spoken == null) return null;
        Matcher accessible = COUNT.matcher(spoken);
        return accessible.matches() && accessible.group(2) != null ? visible.group(1) : null;
    }
}
