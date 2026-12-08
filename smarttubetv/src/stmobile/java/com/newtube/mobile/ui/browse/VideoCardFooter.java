package com.newtube.mobile.ui.browse;

import android.text.TextUtils;
import android.view.View;
import android.widget.TextView;

import androidx.core.view.ViewCompat;

import com.liskovsoft.mediaserviceinterfaces.data.VideoCardInfo;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.tv.R;
import com.newtube.mobile.ui.common.MetaSeparator;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class VideoCardFooter {
    // Only replace a known views label after a complete count, including its magnitude.
    private static final Pattern COUNT = Pattern.compile(
            "[\\p{Z}\\s\\p{Cf}]*([\\p{Nd}]+(?:[.,'’\\u066B\\u066C\\u00A0\\u202F ][\\p{Nd}]+)*"
                    + "(?:[\\p{Z}\\s]?(?:[KMBT]|thousand|million|billion|Tr|N|тыс\\.?|млн\\.?|млрд\\.?|"
                    + "tys\\.?|mln|mil|mi|Mio\\.?|Mrd\\.?|ألف|مليون|مليار|हज़ार|लाख|करोड़|[万萬亿億만억천]))?)"
                    + "(?:[\\p{Z}\\s\\p{Cf}]+(?:views?|просмотр(?:ов|а)?|перегляд(?:ів|и)?|lượt xem|"
                    + "vistas?|visualiza(?:ção|ções)|vues?|Aufruf(?:e)?|wyświetleń|مشاهدة|مشاهدات)"
                    + "|[\\p{Z}\\s\\p{Cf}]*(?:回視聴|次观看|次觀看|조회수|회))"
                    + "[\\p{Z}\\s\\p{Cf}]*",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

    private final TextView mName;
    private final TextView mMeta;
    private final View mIdentity;

    VideoCardFooter(View card) {
        mName = card.findViewById(R.id.video_channel_name);
        mMeta = card.findViewById(R.id.video_meta);
        mIdentity = card.findViewById(R.id.video_channel_identity);
        ViewCompat.setScreenReaderFocusable(mMeta, true);
    }

    void bind(Video video) {
        boolean singleVideo = VideoCardAdapter.VideoViewHolder.hasChannelAvatar(video);
        VideoCardInfo info = singleVideo && video.downloadId == null ? video.cardInfo : null;
        String name = singleVideo ? first(video.channelHandle, info == null ? null : info.channelHandle,
                info == null ? null : info.channelName, legacyName(video)) : null;
        mName.setText(name);
        mName.setVisibility(name == null ? View.GONE : View.VISIBLE);

        CharSequence details = info == null ? video.getSecondTitle() : info.details;
        if (info == null && name != null && details != null) {
            String subtitle = details.toString().trim();
            if (subtitle.equals(video.author)) {
                details = null;
            } else if (video.author != null) {
                String prefix = video.author.trim() + " " + Video.TERTIARY_TEXT_DELIM;
                if (subtitle.startsWith(prefix)) {
                    details = subtitle.substring(prefix.length()).trim();
                }
            }
        }
        if (!singleVideo && TextUtils.isEmpty(details)) {
            details = video.getAuthor();
        }

        String count = info == null || video.isLive || video.isUpcoming ? null : compactCount(info.viewCount);
        if (info != null && count == null && !TextUtils.isEmpty(info.viewCount)) {
            details = join(info.viewCount, details);
        }
        mMeta.setCompoundDrawablesRelativeWithIntrinsicBounds(
                count == null ? 0 : R.drawable.ic_video_card_views, 0, 0, 0);
        mMeta.setCompoundDrawablePadding(mMeta.getResources().getDimensionPixelSize(R.dimen.mobile_card_meta_icon_gap));
        mMeta.setText(join(count, details));
        mMeta.setContentDescription(count == null ? null
                : join(first(info.spokenViewCount, info.viewCount), details));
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
        return video.isSynced || video.mediaItem == null || video.downloadId != null ? video.author : null;
    }

    private static String compactCount(String label) {
        if (label == null) return null;
        Matcher matcher = COUNT.matcher(label);
        return matcher.matches() ? matcher.group(1) : null;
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
