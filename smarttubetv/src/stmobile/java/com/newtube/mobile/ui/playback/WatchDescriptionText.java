package com.newtube.mobile.ui.playback;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Build;
import android.text.Spannable;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.ClickableSpan;
import android.text.style.ImageSpan;
import android.text.style.StrikethroughSpan;
import android.text.style.StyleSpan;
import android.text.style.TtsSpan;
import android.text.style.URLSpan;
import android.text.style.UnderlineSpan;
import android.text.util.Linkify;
import android.view.View;

import androidx.annotation.NonNull;

import com.liskovsoft.mediaserviceinterfaces.data.MediaDescription;
import com.liskovsoft.smartyoutubetv2.tv.R;
import com.liskovsoft.smartyoutubetv2.tv.ui.main.IntentRouterActivity;

import java.net.URI;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class WatchDescriptionText {
    interface Actions {
        void seek(long positionMs);
        void openVideo(String videoId, int seconds);
        void openChannel(String channelId);
        void openUrl(Uri url);
        void searchHashtag(String tag);
    }

    // YouTube's single-character emphasis markers must flank a word or phrase on one line.
    private static final Pattern EMPHASIS = Pattern.compile(
            "(?<![^\\s(\\[\\{\"“‘:])([*_\\-])(?![\\s*_\\-])"
                    + "((?:(?!\\1)[^\\r\\n])+?)(?<![\\s\\\\])\\1(?!\\1)(?=$|[\\s\\p{P}])");
    private static final Pattern TIME = Pattern.compile(
            "(?<![\\p{L}\\d:/])(?:(\\d{1,4}):)?(\\d{1,4}):([0-5]\\d)(?![\\p{L}\\d:])");
    private static final Pattern HANDLE = Pattern.compile(
            "(?<![\\p{L}\\p{N}\\p{M}_@.])@([\\p{L}\\p{N}][\\p{L}\\p{N}\\p{M}_.-]{0,28}[\\p{L}\\p{N}\\p{M}])"
                    + "(?![\\p{L}\\p{N}\\p{M}_@])");
    private static final Pattern HASHTAG = Pattern.compile(
            "(?<![\\p{L}\\p{M}\\p{N}_#])#[\\p{L}\\p{N}_][\\p{L}\\p{M}\\p{N}_]*");
    // Linkify can end at the fragment marker for some Unicode URLs.
    private static final Pattern WEB_TOKEN = Pattern.compile(
            "(?iu)(?:\\b[a-z][a-z0-9+.-]*://|\\bwww\\.|\\b[\\p{L}\\p{N}.-]+\\.[\\p{L}]{2,}(?=[/?#]))"
                    + "[^\\s<>\"“”()\\[\\]{}]+");
    private static final Pattern WEB_LABEL_PREFIX = Pattern.compile("(?i)^https?://(?:www\\.)?");
    private static final Pattern VIDEO_ID = Pattern.compile("[A-Za-z0-9_-]{11}");
    private static final int SPAN_FLAGS = Spanned.SPAN_EXCLUSIVE_EXCLUSIVE;

    private WatchDescriptionText() {}

    static Spanned render(Context context, MediaDescription description, String videoId, Actions actions) {
        SpannableStringBuilder text = new SpannableStringBuilder(description.text);
        List<Link> links = new ArrayList<>();
        for (MediaDescription.Run run : description.runs) {
            if (!validRange(text, run.start(), run.end())) continue;
            applyStyle(text, run);
            Link link = commandLink(run, text.subSequence(run.start(), run.end()).toString(), videoId, actions);
            if (link != null) text.setSpan(link, run.start(), run.end(), SPAN_FLAGS);
        }

        applyYouTubeEmphasis(text);
        for (Link link : text.getSpans(0, text.length(), Link.class)) {
            addLink(links, new Link(text.getSpanStart(link), text.getSpanEnd(link), link.action(), link.service()));
            text.removeSpan(link);
        }
        String visibleText = text.toString();
        SpannableStringBuilder detected = new SpannableStringBuilder(visibleText);
        Linkify.addLinks(detected, Linkify.WEB_URLS);
        for (URLSpan span : detected.getSpans(0, detected.length(), URLSpan.class)) {
            Link link = urlLink(detected.getSpanStart(span), detected.getSpanEnd(span),
                    span.getURL(), actions);
            if (link != null) addLink(links, link);
        }

        Matcher tags = HASHTAG.matcher(visibleText);
        Matcher webTokens = WEB_TOKEN.matcher(visibleText);
        boolean hasWebToken = webTokens.find();
        while (tags.find()) {
            while (hasWebToken && webTokens.end() <= tags.start()) hasWebToken = webTokens.find();
            if (insideUrl(detected, tags.start())
                    || (hasWebToken && webTokens.start() < tags.end() && webTokens.end() > tags.start())) continue;
            String tag = tags.group();
            addLink(links, new Link(tags.start(), tags.end(), () -> actions.searchHashtag(tag), null));
        }

        Matcher handles = HANDLE.matcher(visibleText);
        while (handles.find()) {
            Uri channel = new Uri.Builder().scheme("https").authority("www.youtube.com")
                    .appendPath(handles.group()).build();
            addLink(links, new Link(handles.start(), handles.end(), () -> actions.openUrl(channel), Service.YOUTUBE));
        }

        Matcher times = TIME.matcher(visibleText);
        while (times.find()) {
            long hours = times.group(1) != null ? Long.parseLong(times.group(1)) : 0;
            long minutes = Long.parseLong(times.group(2));
            if (times.group(1) != null && minutes >= 60) continue;
            long seconds = hours * 3600 + minutes * 60 + Long.parseLong(times.group(3));
            addLink(links, new Link(times.start(), times.end(), () -> actions.seek(seconds * 1000), null));
        }

        // Edit labels and insert icons from the end so remaining positions stay valid.
        links.sort(Comparator.comparingInt(Link::start).reversed());
        for (Link link : links) {
            int end = link.end();
            Matcher prefix = WEB_LABEL_PREFIX.matcher(text.subSequence(link.start(), end));
            if (prefix.find() && link.start() + prefix.end() < end) {
                // Keep the original action and spans while shortening a displayed raw URL.
                text.delete(link.start(), link.start() + prefix.end());
                end -= prefix.end();
            }
            int extra = link.service() == null ? 0 : insertIcon(context, text, link.start(), link.service());
            text.setSpan(new ClickableSpan() {
                @Override public void onClick(@NonNull View widget) {
                    link.action().run();
                }
            }, link.start(), end + extra, SPAN_FLAGS);
        }
        return text;
    }

    private static void applyYouTubeEmphasis(SpannableStringBuilder text) {
        Matcher matcher = EMPHASIS.matcher(text.toString());
        if (!matcher.find()) return;
        SpannableStringBuilder rawUrls = new SpannableStringBuilder(text.toString());
        Linkify.addLinks(rawUrls, Linkify.WEB_URLS);
        List<int[]> delimiters = new ArrayList<>();
        do {
            int opening = matcher.start();
            if (insideUrl(rawUrls, opening)) continue;
            int start = matcher.start(2);
            int end = matcher.end(2);
            switch (text.charAt(matcher.start())) {
                case '*': text.setSpan(new StyleSpan(Typeface.BOLD), start, end, SPAN_FLAGS); break;
                case '_': text.setSpan(new StyleSpan(Typeface.ITALIC), start, end, SPAN_FLAGS); break;
                case '-': text.setSpan(new StrikethroughSpan(), start, end, SPAN_FLAGS); break;
                default: throw new AssertionError("Unexpected emphasis marker");
            }
            delimiters.add(new int[] {opening, end});
        } while (matcher.find());
        // The builder adjusts existing UTF-16 span ranges as each delimiter is removed.
        for (int i = delimiters.size() - 1; i >= 0; i--) {
            int[] pair = delimiters.get(i);
            text.delete(pair[1], pair[1] + 1);
            text.delete(pair[0], pair[0] + 1);
        }
    }

    private static boolean insideUrl(Spanned urls, int offset) {
        for (URLSpan link : urls.getSpans(offset, offset + 1, URLSpan.class)) {
            if (urls.getSpanStart(link) < offset) return true;
        }
        return false;
    }

    private static boolean validRange(CharSequence text, int start, int end) {
        return start >= 0 && start < end && end <= text.length()
                && !splitsSurrogate(text, start) && !splitsSurrogate(text, end);
    }

    private static boolean splitsSurrogate(CharSequence text, int offset) {
        return offset > 0 && offset < text.length()
                && Character.isSurrogatePair(text.charAt(offset - 1), text.charAt(offset));
    }

    private static void applyStyle(Spannable text, MediaDescription.Run run) {
        int style = run.style();
        if ((style & MediaDescription.BOLD) != 0) {
            text.setSpan(new StyleSpan(Typeface.BOLD), run.start(), run.end(), SPAN_FLAGS);
        }
        if ((style & MediaDescription.ITALIC) != 0) {
            text.setSpan(new StyleSpan(Typeface.ITALIC), run.start(), run.end(), SPAN_FLAGS);
        }
        if ((style & MediaDescription.STRIKE) != 0) {
            text.setSpan(new StrikethroughSpan(), run.start(), run.end(), SPAN_FLAGS);
        }
        if ((style & MediaDescription.UNDERLINE) != 0) {
            text.setSpan(new UnderlineSpan(), run.start(), run.end(), SPAN_FLAGS);
        }
    }

    private static Link commandLink(MediaDescription.Run run, String label, String currentVideo, Actions actions) {
        Uri target = safeWebUrl(run.url());
        if (target != null && hostMatches(target.getHost(), "youtube.com") && HASHTAG.matcher(label).matches()) {
            List<String> path = target.getPathSegments();
            if (path.size() == 2 && "hashtag".equals(path.get(0))) {
                return new Link(run.start(), run.end(), () -> actions.searchHashtag(label), null);
            }
        }
        if (run.seconds() >= 0 && (run.videoId() == null || TextUtils.equals(currentVideo, run.videoId()))) {
            return new Link(run.start(), run.end(), () -> actions.seek(run.seconds() * 1000L), null);
        }
        if (run.videoId() != null && VIDEO_ID.matcher(run.videoId()).matches()) {
            return new Link(run.start(), run.end(), () -> actions.openVideo(run.videoId(), run.seconds()), Service.YOUTUBE);
        }
        if (run.channelId() != null) {
            return new Link(run.start(), run.end(), () -> actions.openChannel(run.channelId()), Service.YOUTUBE);
        }
        return urlLink(run.start(), run.end(), run.url(), actions);
    }

    private static Link urlLink(int start, int end, String value, Actions actions) {
        Uri uri = safeWebUrl(value);
        return uri == null ? null : new Link(start, end, () -> actions.openUrl(uri), serviceFor(uri));
    }

    static Uri safeWebUrl(String value) {
        if (value == null) return null;
        if (value.startsWith("/redirect?") || value.startsWith("/watch?") ||
                value.startsWith("/channel/") || value.startsWith("/hashtag/") || value.startsWith("/@")) {
            value = "https://www.youtube.com" + value;
        }
        Uri uri = parseWeb(value);
        if (uri != null && hostMatches(uri.getHost(), "youtube.com") && "/redirect".equals(uri.getPath())) {
            return parseWeb(uri.getQueryParameter("q"));
        }
        return uri;
    }

    private static Uri parseWeb(String value) {
        if (value == null) return null;
        try {
            URI parsed = URI.create(value);
            String scheme = parsed.getScheme();
            return ("https".equalsIgnoreCase(scheme) || "http".equalsIgnoreCase(scheme))
                    && parsed.getHost() != null && parsed.getRawUserInfo() == null
                    ? Uri.parse(value).normalizeScheme() : null;
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    static boolean hostMatches(String host, String domain) {
        if (host == null) return false;
        String name = host.toLowerCase(Locale.ROOT);
        return name.equals(domain) || name.endsWith("." + domain);
    }

    static boolean isYouTubeUrl(Uri url) {
        return hostMatches(url.getHost(), "youtube.com") || hostMatches(url.getHost(), "youtu.be");
    }

    static boolean isYouTubeAppLink(Uri url) {
        if (!isYouTubeUrl(url)) return false;
        List<String> path = url.getPathSegments();
        if (hostMatches(url.getHost(), "youtu.be")) {
            return path.size() == 1 && VIDEO_ID.matcher(path.get(0)).matches();
        }
        if (path.isEmpty()) return false;
        String page = path.get(0);
        if (page.startsWith("@") && page.length() > 1) return true;
        switch (page) {
            case "watch":
                String id = url.getQueryParameter("v");
                return path.size() == 1 && id != null && VIDEO_ID.matcher(id).matches();
            case "shorts":
            case "live":
            case "embed":
                return path.size() == 2 && VIDEO_ID.matcher(path.get(1)).matches();
            case "channel":
                return path.size() >= 2 && path.get(1).matches("UC[A-Za-z0-9_-]{22}");
            case "c":
            case "user":
                return path.size() >= 2;
            case "playlist":
                return path.size() == 1 && !TextUtils.isEmpty(url.getQueryParameter("list"));
            case "results":
                return path.size() == 1 && !TextUtils.isEmpty(url.getQueryParameter("search_query"));
            default:
                return false;
        }
    }

    static Intent externalIntent(Context context, Uri url) {
        Intent web = new Intent(Intent.ACTION_VIEW, url);
        if (!isYouTubeUrl(url)) return web;
        // Android's default app can be Salut, whose manifest filter also claims unsupported paths.
        return Intent.createChooser(web, null).putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS,
                new ComponentName[] {new ComponentName(context, IntentRouterActivity.class)});
    }

    private static Service serviceFor(Uri uri) {
        String host = uri.getHost();
        if (hostMatches(host, "t.me") || hostMatches(host, "telegram.me") || hostMatches(host, "telegram.org")) {
            return Service.TELEGRAM;
        }
        if (hostMatches(host, "twitch.tv")) return Service.TWITCH;
        if (isYouTubeUrl(uri)) return Service.YOUTUBE;
        return null;
    }

    private static int insertIcon(Context context, SpannableStringBuilder text, int start, Service service) {
        Drawable icon = context.getDrawable(service.icon);
        if (icon == null) return 0;
        icon.setBounds(0, 0, icon.getIntrinsicWidth(), icon.getIntrinsicHeight());
        ImageSpan span = new ImageSpan(icon, ImageSpan.ALIGN_BASELINE);
        if (Build.VERSION.SDK_INT >= 30) span.setContentDescription(service.label);
        text.insert(start, "\uFFFC\u00A0");
        text.setSpan(span, start, start + 1, SPAN_FLAGS);
        if (Build.VERSION.SDK_INT < 30) {
            text.setSpan(new TtsSpan.TextBuilder(service.label).build(), start, start + 1, SPAN_FLAGS);
        }
        return 2;
    }

    private static void addLink(List<Link> links, Link link) {
        for (Link existing : links) {
            if (existing.start() < link.end() && link.start() < existing.end()) return;
        }
        links.add(link);
    }

    private record Link(int start, int end, Runnable action, Service service) {}

    private enum Service {
        TELEGRAM("Telegram", R.drawable.ic_description_telegram),
        TWITCH("Twitch", R.drawable.ic_description_twitch),
        YOUTUBE("YouTube", R.drawable.ic_description_youtube);

        final String label;
        final int icon;

        Service(String label, int icon) {
            this.label = label;
            this.icon = icon;
        }
    }
}
