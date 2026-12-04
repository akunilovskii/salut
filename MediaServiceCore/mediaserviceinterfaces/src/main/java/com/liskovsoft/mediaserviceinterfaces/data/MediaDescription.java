package com.liskovsoft.mediaserviceinterfaces.data;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Description text and typed annotations indexed in UTF-16, as in Android and /next. */
public final class MediaDescription {
    public static final int BOLD = 1;
    public static final int ITALIC = 2;
    public static final int STRIKE = 4;
    public static final int UNDERLINE = 8;

    public record Run(int start, int end, int style, String url, String channelId,
                      String videoId, int seconds) {}

    public final String text;
    public final List<Run> runs;

    public MediaDescription(String text, List<Run> runs) {
        this.text = text;
        this.runs = Collections.unmodifiableList(new ArrayList<>(runs));
    }
}
