package com.newtube.mobile.ui.browse;

import android.text.TextUtils;
import android.view.View;
import android.widget.TextView;

import androidx.core.view.ViewCompat;

import com.liskovsoft.mediaserviceinterfaces.data.VideoCardInfo;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.tv.R;
import com.newtube.mobile.ui.common.MetaSeparator;

public final class VideoCardFooter {
    private final TextView mName;
    private final TextView mMeta;
    private final View mIdentity;

    VideoCardFooter(View card) {
        this(card.findViewById(R.id.video_channel_name), card.findViewById(R.id.video_meta),
                card.findViewById(R.id.video_channel_identity));
    }

    public VideoCardFooter(TextView name, TextView meta, View identity) {
        mName = name;
        mMeta = meta;
        mIdentity = identity;
        ViewCompat.setScreenReaderFocusable(mMeta, true);
    }

    void bind(Video video) {
        boolean singleVideo = VideoCardAdapter.VideoViewHolder.hasChannelAvatar(video);
        bind(video, singleVideo, false);
    }

    public void bindPlaylistVideo(Video video) {
        bind(video, video.hasVideo(), true);
    }

    private void bind(Video video, boolean singleVideo, boolean playlistRow) {
        String author = legacyName(video);
        VideoCardInfo info = singleVideo && video.downloadId == null ? video.cardInfo : null;
        if (singleVideo && video.downloadId == null && (info == null || playlistRow)) {
            VideoCardInfo saved = VideoCardInfo.fromSavedSubtitle(video.getSecondTitle(),
                    first(info == null ? null : info.channelName, author), video.isLive, video.isUpcoming);
            if (info == null) {
                info = saved;
            } else if (saved != null) {
                info = new VideoCardInfo(first(info.channelName, saved.channelName), info.channelHandle,
                        first(info.viewCount, saved.viewCount), first(info.spokenViewCount, saved.spokenViewCount),
                        TextUtils.isEmpty(info.details) ? saved.details : info.details);
            }
        }
        String name = singleVideo ? first(video.channelHandle, info == null ? null : info.channelHandle,
                info == null ? null : info.channelName, author) : null;
        mName.setText(name);
        mName.setVisibility(name == null ? View.GONE : View.VISIBLE);

        CharSequence details = info != null ? info.details : null;
        if (!singleVideo) {
            details = TextUtils.isEmpty(video.getSecondTitle()) ? video.getAuthor() : video.getSecondTitle();
        } else if (video.downloadId != null) {
            details = downloadStatus(video.getSecondTitle(), author);
        } else if (playlistRow && name == null && TextUtils.isEmpty(details)
                && (info == null || TextUtils.isEmpty(info.viewCount))) {
            details = video.getSecondTitle();
        }

        String views = info == null ? null : info.viewCount;
        String count = video.isLive || video.isUpcoming ? null : VideoCardInfo.compactViewCount(views);
        if (count == null && !video.isLive && !video.isUpcoming && VideoCardInfo.isBareViewCount(views)) {
            count = views;
        }
        String spoken = info == null ? null : info.spokenViewCount;
        if (count == null && views != null) {
            details = join(views, details);
        } else if (count != null && (TextUtils.isEmpty(spoken) || spoken.equals(count))) {
            spoken = VideoCardInfo.isBareViewCount(views)
                    ? mMeta.getResources().getQuantityString(R.plurals.mobile_card_spoken_views,
                            "1".equals(count) ? 1 : 1000, count)
                    : views;
        }
        mMeta.setCompoundDrawablesRelativeWithIntrinsicBounds(
                count == null ? 0 : R.drawable.ic_video_card_views, 0, 0, 0);
        mMeta.setCompoundDrawablePadding(mMeta.getResources().getDimensionPixelSize(R.dimen.mobile_card_meta_icon_gap));
        mMeta.setText(join(count, details));
        mMeta.setContentDescription(count == null ? null
                : join(spoken, details));
        mMeta.setVisibility(TextUtils.isEmpty(mMeta.getText()) ? View.GONE : View.VISIBLE);
    }

    void bindChannelClick(View.OnClickListener click) {
        mIdentity.setOnClickListener(click);
        mIdentity.setClickable(click != null);
        mIdentity.setFocusable(click != null);
        mName.setImportantForAccessibility(click == null
                ? View.IMPORTANT_FOR_ACCESSIBILITY_AUTO : View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        CharSequence name = mName.getText();
        mIdentity.setContentDescription(click == null ? null : TextUtils.isEmpty(name)
                ? mIdentity.getContext().getString(R.string.open_channel)
                : mIdentity.getContext().getString(R.string.mobile_card_go_to_channel, name));
    }

    private static String legacyName(Video video) {
        // Feed wrappers can supply a badge or even the entire subtitle in the legacy author field.
        return (video.isSynced || video.mediaItem == null || video.downloadId != null)
                && !VideoCardInfo.hasCompactSeparator(video.author) ? video.author : null;
    }

    private static CharSequence downloadStatus(CharSequence subtitle, String author) {
        if (author == null || subtitle == null) return subtitle;
        String text = subtitle.toString();
        String prefix = author + MetaSeparator.DOT;
        return text.startsWith(prefix) ? text.substring(prefix.length()) : text;
    }

    private static CharSequence join(CharSequence first, CharSequence second) {
        if (TextUtils.isEmpty(first)) return second;
        if (TextUtils.isEmpty(second)) return first;
        return TextUtils.concat(first, MetaSeparator.DOT, second);
    }

    private static String first(String... values) {
        for (String value : values) {
            if (value != null && !value.trim().isEmpty()) return value.trim();
        }
        return null;
    }
}
