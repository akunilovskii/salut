package com.liskovsoft.mediaserviceinterfaces.data;

/** The original, localized fields of a feed video, before they become a single subtitle. */
public final class VideoCardInfo {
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
