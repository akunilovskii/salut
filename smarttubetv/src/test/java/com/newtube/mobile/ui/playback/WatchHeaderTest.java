package com.newtube.mobile.ui.playback;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.os.Looper;
import android.os.Bundle;
import android.os.SystemClock;
import android.net.Uri;
import android.text.Spanned;
import android.text.style.ClickableSpan;
import android.text.style.ImageSpan;
import android.text.style.StyleSpan;
import android.view.ContextThemeWrapper;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;

import androidx.activity.ComponentActivity;
import androidx.core.widget.NestedScrollView;

import com.liskovsoft.mediaserviceinterfaces.data.MediaDescription;
import com.liskovsoft.mediaserviceinterfaces.data.MediaItemMetadata;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.mediaserviceinterfaces.data.LiveBroadcast;
import com.liskovsoft.youtubeapi.service.data.YouTubeMediaItemMetadata;
import com.liskovsoft.smartyoutubetv2.tv.R;

import java.util.List;
import java.util.Locale;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.shadows.ShadowChoreographer;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, manifest = Config.NONE, application = Application.class, qualifiers = "mdpi")
@ConscryptMode(ConscryptMode.Mode.OFF)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class WatchHeaderTest {
    private ComponentActivity mActivity;
    private View mHeader;
    private TextView mTitle;
    private Context mTheme;

    @Before public void setUp() {
        mActivity = Robolectric.buildActivity(ComponentActivity.class).setup().get();
        inflateHeader(1f);
    }

    @After public void tearDown() { mActivity.finish(); }

    @Test public void titleMetadataMoreAndPaddingRouteToOneClickAction() {
        assertEquals("Creator 12 likes 40K views 1 hour ago", WatchMetadataLine.format(
                "Creator", "Creator · 40K views • 1 hour ago", "12 likes", null));
        measure(411);
        int[] clicks = {0};
        mHeader.setOnClickListener(view -> clicks[0]++);
        tap(mTitle.getLeft() + 10, mTitle.getTop() + mTitle.getHeight() / 2f);
        View row = mHeader.findViewById(R.id.mobile_watch_meta_row);
        tap(row.getLeft() + 10, row.getTop() + row.getHeight() / 2f);
        View expand = mHeader.findViewById(R.id.mobile_watch_expand);
        tap(row.getLeft() + expand.getLeft() + expand.getWidth() / 2f,
                row.getTop() + expand.getTop() + expand.getHeight() / 2f);
        tap(1, 1);
        assertEquals(4, clicks[0]);
        assertFalse(mTitle.isClickable());
        assertFalse(row.isClickable());
        assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO, expand.getImportantForAccessibility());
        assertTrue(mHeader.getHeight() >= 48);
    }

    @Test public void opensDetailsWithIndependentScrollAndResetsThePreviewOnReopen() {
        FrameLayout parent = new FrameLayout(mTheme);
        View host = LayoutInflater.from(mTheme).inflate(R.layout.activity_mobile_playback, parent, false);
        View header = host.findViewById(R.id.mobile_watch_header);
        View details = host.findViewById(R.id.mobile_watch_details);
        NestedScrollView page = host.findViewById(R.id.mobile_watch_scroll);
        android.widget.LinearLayout content = host.findViewById(R.id.mobile_watch_content);
        content.addView(new View(mTheme), new android.widget.LinearLayout.LayoutParams(-1, 1200));
        mActivity.setContentView(host);

        long[] seekMs = {-1};
        Uri[] destination = {null};
        WatchDetailsPanel panel = new WatchDetailsPanel(mActivity, details, page, header, () -> true, () -> {}, new WatchDescriptionText.Actions() {
            @Override public void seek(long value) { seekMs[0] = value; }
            @Override public void openVideo(String id, int seconds) {}
            @Override public void openChannel(String id) {}
            @Override public void searchHashtag(String tag) {}
            @Override public void openUrl(Uri url) { destination[0] = url; }
        });
        String text = "🎬 Intro 1:23\n\nTelegram\nLine four\nLine five\nLine six\nLong body\n".repeat(4);
        int word = text.indexOf("Telegram");
        MediaDescription description = new MediaDescription(text, List.of(
                new MediaDescription.Run(word, word + 8, MediaDescription.BOLD,
                        "https://www.youtube.com/redirect?q=https%3A%2F%2Ft.me%2Fcreator", null, null, -1)));
        panel.bind("abcdefghijk", "A long title that wraps onto multiple lines at phone width",
                "Creator", null, null, "111K", WatchDetailsPanel.viewsStat(mTheme.getResources(), "7,200,000 views", false),
                WatchLiveStatus.uploadDetailsDate(mTheme.getResources(), "Nov 26, 2022"), description);
        layout(host);
        page.scrollTo(0, 90);
        header.performClick();
        layout(host);
        layout(host);

        View close = details.findViewById(R.id.mobile_watch_details_close);
        NestedScrollView detailsScroll = details.findViewById(R.id.mobile_watch_details_scroll);
        TextView body = details.findViewById(R.id.mobile_watch_details_text);
        TextView toggle = details.findViewById(R.id.mobile_watch_details_toggle);
        assertEquals(48, close.getWidth());
        assertEquals(48, close.getHeight());
        assertEquals(0, detailsScroll.getTop());
        assertEquals(0, close.getTop());
        assertEquals(details, close.getParent());
        View title = details.findViewById(R.id.mobile_watch_details_title);
        assertTrue(title.getTop() < close.getBottom());
        assertTrue(title.getRight() <= close.getLeft());
        assertEquals(body.getWidth(), toggle.getWidth());
        assertEquals(40, toggle.getHeight());
        assertEquals(12, toggle.getTop() - body.getBottom());
        assertStat(details, R.id.mobile_watch_details_likes, "111K", "Likes");
        assertStat(details, R.id.mobile_watch_details_views, "7.2M", "Views");
        String localMonthDay = WatchLiveStatus.calendarDate(mTheme.getResources(),
                java.util.Date.from(java.time.Instant.parse("2022-11-26T12:00:00Z")), true).split("\n")[0];
        assertStat(details, R.id.mobile_watch_details_date, "2022", localMonthDay);
        assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS, page.getImportantForAccessibility());
        assertEquals("Show more", toggle.getText().toString());
        assertFalse(body.getText().toString().endsWith("…"));
        assertEquals(5, body.getLineCount());

        Spanned preview = (Spanned) body.getText();
        assertEquals(1, preview.getSpans(0, preview.length(), ImageSpan.class).length);
        assertEquals(1, preview.getSpans(0, preview.length(), StyleSpan.class).length);
        for (ClickableSpan link : preview.getSpans(0, preview.length(), ClickableSpan.class)) link.onClick(body);
        assertEquals(83_000L, seekMs[0]);
        assertEquals("https://t.me/creator", destination[0].toString());

        toggle.performClick();
        layout(host);
        assertEquals(View.GONE, toggle.getVisibility());
        assertTrue(body.getText().toString().contains("Line six"));
        int closeTop = close.getTop();
        float closeY = close.getY();
        detailsScroll.scrollTo(0, 140);
        assertEquals(closeTop, close.getTop());
        assertEquals(closeY, close.getY(), 0f);
        assertTrue(detailsScroll.getScrollY() > 0);
        assertEquals(90, page.getScrollY());
        assertTrue(close.performClick());
        assertEquals(View.GONE, details.getVisibility());
        assertEquals(90, page.getScrollY());

        header.performClick();
        layout(host);
        assertEquals(0, detailsScroll.getScrollY());
        assertEquals("Show more", toggle.getText().toString());
        mActivity.getOnBackPressedDispatcher().onBackPressed();
        assertEquals(View.GONE, details.getVisibility());
        assertEquals(90, page.getScrollY());

        panel.bind("abcdefghijk", "Short", null, null, null, null, null, null,
                new MediaDescription("Short description", List.of()));
        header.performClick();
        layout(host);
        assertEquals("Short description", body.getText().toString());
        assertEquals(View.GONE, toggle.getVisibility());

        // The Pixel references show one preview line after a five-line opening paragraph,
        // and a five-line preview for a description that starts with separated links.
        String paragraph = "Opening line\nSecond line\nThird line\nFourth line\nFifth line";
        String links = "*DonationAlerts:* https://example.org/\n\nBoosty\nPatreon";
        String tail = "\nNext line\nMore details\nMore information\nLast line";
        String[] excerpts = {paragraph + "\n", links};
        int[] previewLines = {7, 5};
        for (int index = 0; index < excerpts.length; index++) {
            panel.bind("abcdefghijk", "Video", null, null, null, null, null, null,
                    new MediaDescription(excerpts[index] + tail, List.of()));
            layout(host);
            assertEquals(previewLines[index], body.getLineCount());
            assertTrue(body.getText().toString().endsWith("Next line"));
            assertFalse(body.getText().toString().contains("More details"));
            assertEquals(View.VISIBLE, toggle.getVisibility());
            assertEquals(View.VISIBLE, body.getVisibility());
            toggle.performClick();
            layout(host);
            assertTrue(body.getText().toString().endsWith("Last line"));
            assertEquals(View.GONE, toggle.getVisibility());
            panel.close();
            header.performClick();
        }
    }

    @Test public void transcriptFiltersCuesSeeksAndReturnsToDescriptionScroll() {
        FrameLayout parent = new FrameLayout(mTheme);
        View host = LayoutInflater.from(mTheme).inflate(R.layout.activity_mobile_playback, parent, false);
        mActivity.setContentView(host);
        View details = host.findViewById(R.id.mobile_watch_details);
        View header = host.findViewById(R.id.mobile_watch_header);
        NestedScrollView page = host.findViewById(R.id.mobile_watch_scroll);
        long[] seek = {-1};
        var english = transcriptTrack("en");
        var russian = transcriptTrack("ru");
        assertEquals(russian, WatchTranscriptPanel.orderedTracks(List.of(english, russian),
                Locale.forLanguageTag("ru-RU")).get(0));
        WatchDetailsPanel panel = new WatchDetailsPanel(mActivity, details, page, header,
                () -> true, () -> {}, new WatchDescriptionText.Actions() {
            @Override public void seek(long value) {}
            @Override public void openVideo(String id, int seconds) {}
            @Override public void openChannel(String id) {}
            @Override public void searchHashtag(String tag) {}
            @Override public void openUrl(Uri url) {}
        });
        var cues = new java.util.ArrayList<>(List.of(new com.newtube.mobile.player.Media3SourceFactory.TranscriptCue(
                27_000, 29_000, "Good morning. How are you?"),
                new com.newtube.mobile.player.Media3SourceFactory.TranscriptCue(30_000, 32_000, "Welcome.")));
        for (int i = 0; i < 12; i++) {
            cues.add(new com.newtube.mobile.player.Media3SourceFactory.TranscriptCue(
                    33_000 + 2_000L * i, 35_000 + 2_000L * i, "Later speech " + i));
        }
        var chapter = Video.from("iG9CE55wbtY");
        chapter.title = "Introduction";
        long[] playback = {27_500};
        panel.attachTranscript(track -> cues, position -> seek[0] = position, () -> playback[0]);
        panel.setTranscriptChapters(List.of(chapter));
        panel.setTranscriptTracks(List.of(english));
        panel.bind("iG9CE55wbtY", "TED", "TED", null, null, null, null, null,
                new MediaDescription("Description line\n".repeat(40), List.of()));
        View entry = details.findViewById(R.id.mobile_watch_transcript_entry);
        assertEquals(View.GONE, entry.getVisibility());
        io.reactivex.rxjava3.plugins.RxJavaPlugins.setIoSchedulerHandler(
                scheduler -> io.reactivex.rxjava3.schedulers.Schedulers.trampoline());
        ShadowChoreographer.setPaused(true);
        try {
            header.performClick();
            shadowOf(Looper.getMainLooper()).idle();
            layout(host);
            assertEquals(View.VISIBLE, entry.getVisibility());
            details.findViewById(R.id.mobile_watch_details_toggle).performClick();
            layout(host);
            NestedScrollView description = details.findViewById(R.id.mobile_watch_details_scroll);
            description.scrollTo(0, 70);
            int scroll = description.getScrollY();
            assertTrue(scroll > 0);
            entry.findViewById(R.id.mobile_watch_transcript_show).performClick();
            layout(host);
            var transcript = details.findViewById(R.id.mobile_watch_transcript_panel);
            var list = (androidx.recyclerview.widget.RecyclerView) transcript.findViewById(R.id.mobile_watch_transcript_cues);
            assertEquals(View.VISIBLE, transcript.getVisibility());
            assertEquals(cues.size() + 1, list.getAdapter().getItemCount());
            WatchTranscriptPanel transcriptController = ReflectionHelpers.getField(panel, "mTranscript");
            transcript.findViewById(R.id.mobile_watch_transcript_menu).performClick();
            androidx.appcompat.widget.ListPopupWindow popup = ReflectionHelpers.getField(transcriptController, "mMenu");
            android.widget.ListView menuRows = popup.getListView();
            assertTrue(popup.isShowing());
            assertTrue(menuRows.isItemChecked(1));
            menuRows.performItemClick(null, 1, 1);
            assertTrue(popup.isShowing());
            assertFalse(menuRows.isItemChecked(1));
            var layoutManager = (androidx.recyclerview.widget.LinearLayoutManager) list.getLayoutManager();
            int first = layoutManager.findFirstVisibleItemPosition();
            playback[0] = 54_000;
            shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(200));
            layout(host);
            assertEquals(first, layoutManager.findFirstVisibleItemPosition());
            assertEquals(Integer.valueOf(0), ReflectionHelpers.<Integer>getField(transcriptController, "mActiveCue"));

            playback[0] = 29_849;
            menuRows.performItemClick(null, 1, 1);
            assertTrue(popup.isShowing());
            assertTrue(menuRows.isItemChecked(1));
            assertEquals(Integer.valueOf(-1), ReflectionHelpers.<Integer>getField(transcriptController, "mActiveCue"));
            playback[0] = 29_850;
            shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(25));
            assertEquals(Integer.valueOf(1), ReflectionHelpers.<Integer>getField(transcriptController, "mActiveCue"));
            playback[0] = 27_500;
            shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(25));
            assertEquals(Integer.valueOf(0), ReflectionHelpers.<Integer>getField(transcriptController, "mActiveCue"));
            menuRows.performItemClick(null, 1, 1);
            assertTrue(popup.isShowing());
            assertFalse(menuRows.isItemChecked(1));
            popup.dismiss();
            var search = (android.widget.EditText) transcript.findViewById(R.id.mobile_watch_transcript_query);
            View clear = transcript.findViewById(R.id.mobile_watch_transcript_clear);
            assertEquals(View.VISIBLE, search.getVisibility());
            assertFalse(search.hasFocus());
            assertEquals(View.GONE, clear.getVisibility());
            search.setText("ELCOM");
            layout(host);
            assertEquals(View.VISIBLE, clear.getVisibility());
            assertEquals(1, list.getAdapter().getItemCount());
            androidx.recyclerview.widget.RecyclerView.ViewHolder cue = list.findViewHolderForAdapterPosition(0);
            org.junit.Assert.assertNotNull(cue);
            cue.itemView.performClick();
            assertEquals(30_000, seek[0]);
            assertFalse(ReflectionHelpers.getField(transcriptController, "mFollow"));
            playback[0] = 54_000;
            shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(200));
            assertEquals(Integer.valueOf(1), ReflectionHelpers.<Integer>getField(transcriptController, "mActiveCue"));
            clear.performClick();
            layout(host);
            assertEquals(View.GONE, clear.getVisibility());
            assertEquals(cues.size() + 1, list.getAdapter().getItemCount());
            assertFalse(ReflectionHelpers.getField(transcriptController, "mFollow"));
            mActivity.getOnBackPressedDispatcher().onBackPressed();
            assertEquals(View.GONE, transcript.getVisibility());
            assertEquals(View.VISIBLE, description.getVisibility());
            assertEquals(scroll, description.getScrollY());
            entry.findViewById(R.id.mobile_watch_transcript_show).performClick();
            assertTrue(ReflectionHelpers.getField(transcriptController, "mFollow"));
            panel.close();
            panel.resetTranscript();
            assertEquals(View.GONE, entry.getVisibility());
        } finally {
            ShadowChoreographer.setPaused(false);
            io.reactivex.rxjava3.plugins.RxJavaPlugins.reset();
        }
    }

    private static com.liskovsoft.mediaserviceinterfaces.data.MediaSubtitle transcriptTrack(String language) {
        return new com.liskovsoft.mediaserviceinterfaces.data.MediaSubtitle() {
            @Override public String getBaseUrl() { return "https://www.youtube.com/api/timedtext?lang=" + language; }
            @Override public boolean isTranslatable() { return false; }
            @Override public String getLanguageCode() { return language; }
            @Override public String getVssId() { return language; }
            @Override public String getName() { return language; }
            @Override public String getMimeType() { return "text/vtt"; }
            @Override public String getCodecs() { return "wvtt"; }
            @Override public String getType() { return null; }
        };
    }

    @Config(sdk = 33)
    @Test public void playbackActivityShowsArchiveAndDisclosureAfterSameWidthRebinds() {
        var controller = Robolectric.buildActivity(MobilePlaybackActivity.class);
        MobilePlaybackActivity activity = controller.get();
        activity.setTheme(R.style.Theme_NewTube_Player);
        // Exercise the watch activity without attaching its background media service in Robolectric.
        shadowOf(activity.getApplication()).declareComponentUnbindable(new ComponentName(activity, MobilePlaybackService.class));
        // Let .visible() drain queued work without chasing the player's continuous vsync loop.
        ShadowChoreographer.setPaused(true);
        controller.create(new Bundle()).start().resume().visible();
        try {
            View podcast = activity.findViewById(R.id.mobile_player_podcast);
            View controls = activity.findViewById(R.id.mobile_controls_root);
            assertEquals(controls, ((View) podcast.getParent()).getParent());
            assertFalse(podcast.isSelected());
            activity.showOverlay(false);
            assertFalse(activity.isOverlayShown());
            ReflectionHelpers.callInstanceMethod(activity, "showPodcastUnavailable");
            assertTrue(activity.isOverlayShown());
            assertTrue(podcast.isShown());

            String videoId = "zj4rg9i_ZVo";
            Video video = Video.from(videoId);
            video.title = "IXBT";
            video.description = "*DonationAlerts:* https://donationalerts.com/r/creator\n\n"
                    + "Boosty: https://boosty.to/ixbt\nPatreon: https://patreon.com/ixbt\n"
                    + "Sponsor information\nMore links\nFull description";
            activity.setVideo(video);
            activity.onWatchBroadcast(videoId, LiveBroadcast.UNKNOWN);
            activity.onWatchMetadata(archiveMetadata(videoId, video.description));
            ReflectionHelpers.callInstanceMethod(activity, "releaseWatchMetadata");

            View root = activity.findViewById(R.id.mobile_watch_root);
            TextView subtitle = activity.findViewById(R.id.mobile_watch_meta);
            assertTrue(subtitle.getText().toString().contains("Stream ended"));
            assertFalse(subtitle.getText().toString().contains("3 hours ago"));
            assertTrue(activity.findViewById(R.id.mobile_watch_header).performClick());
            layoutPlaybackRoot(root);
            TextView body = activity.findViewById(R.id.mobile_watch_details_text);
            TextView toggle = activity.findViewById(R.id.mobile_watch_details_toggle);
            assertStat(activity.findViewById(R.id.mobile_watch_details), R.id.mobile_watch_details_date, "Stream ended", "");
            assertStat(root, R.id.mobile_watch_details_likes, "1,235", "Likes");
            assertStat(root, R.id.mobile_watch_details_views, "63K", "Views");
            assertTrue(body.getText().toString().contains("Boosty"));
            assertFalse(body.getText().toString().contains("Full description"));
            assertEquals(View.VISIBLE, toggle.getVisibility());
            assertEquals(40, toggle.getHeight());

            activity.onWatchMetadata(archiveMetadata(videoId, video.description + "\nLate metadata update"));
            activity.setVideo(video);
            layoutPlaybackRoot(root);
            assertEquals(View.VISIBLE, toggle.getVisibility());
            assertEquals(40, toggle.getHeight());
            toggle.performClick();
            layoutPlaybackRoot(root);
            assertTrue(body.getText().toString().contains("Late metadata update"));
            assertEquals(View.GONE, toggle.getVisibility());
            assertStat(root, R.id.mobile_watch_details_date, "Stream ended", "");
            activity.onWatchBroadcast(videoId, new LiveBroadcast(LiveBroadcast.State.ENDED, 0,
                    System.currentTimeMillis() - 45 * 60_000));
            activity.onWatchMetadata(archiveMetadata(videoId, video.description));
            assertStat(root, R.id.mobile_watch_details_date, "45m", "Ago");
            assertStat(root, R.id.mobile_watch_details_likes, "1,235", "Likes");
            assertStat(root, R.id.mobile_watch_details_views, "63K", "Views");
            assertTrue(subtitle.getText().toString().contains("Stream ended 45 minutes ago"));
        } finally {
            controller.pause().stop().destroy();
            ShadowChoreographer.setPaused(false);
        }
    }

    private static void assertStat(View root, int id, String value, String caption) {
        View stat = root.findViewById(id);
        TextView valueView = stat.findViewById(R.id.mobile_watch_details_stat_value);
        TextView captionView = stat.findViewById(R.id.mobile_watch_details_stat_caption);
        assertEquals(value, valueView.getText().toString());
        assertEquals(caption, captionView.getText().toString());
        assertEquals(caption.isEmpty() ? View.GONE : View.VISIBLE, captionView.getVisibility());
        assertEquals(caption.isEmpty() ? value : value + "\n" + caption, stat.getContentDescription().toString());
    }

    private static void layoutPlaybackRoot(View root) {
        int width = 411; // Pixel reference: 1080 px at 420 dpi, in the mdpi test configuration.
        root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(460, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, width, 460);
    }

    private static MediaItemMetadata archiveMetadata(String videoId, String text) {
        YouTubeMediaItemMetadata metadata = new YouTubeMediaItemMetadata() {
            @Override public String getPublishedDate() { return "Streamed live 3 hours ago"; }
            @Override public String getRelativePublishedDate() { return "3 hours ago"; }
            @Override public String getLikeCount() { return "1.2K"; }
            @Override public long getExactLikeCount() { return 1_235; }
            @Override public String getViewCount() { return "63K views"; }
            @Override public MediaDescription getStructuredDescription() {
                return new MediaDescription(text, List.of());
            }
        };
        metadata.setVideoId(videoId);
        metadata.setTitle("IXBT");
        return metadata;
    }

    @Test public void donationAlertsRendersAndLinksInBothDescriptionStates() {
        FrameLayout host = new FrameLayout(mTheme);
        View details = LayoutInflater.from(mTheme).inflate(R.layout.mobile_watch_details, host, false);
        host.addView(details);
        mActivity.setContentView(host);
        Uri[] destination = {null};
        var searched = new java.util.ArrayList<String>();
        WatchDetailsPanel panel = new WatchDetailsPanel(mActivity, details, new View(mTheme), mHeader,
                () -> true, () -> {}, new WatchDescriptionText.Actions() {
            @Override public void seek(long value) {}
            @Override public void openVideo(String id, int seconds) {}
            @Override public void openChannel(String id) {}
            @Override public void searchHashtag(String tag) { searched.add(tag); }
            @Override public void openUrl(Uri url) { destination[0] = url; }
        });
        String url = "https://www.donationalerts.com/r/creator";
        String tag = "#Кириллица";
        String text = "🎬 " + tag + "\n*DonationAlerts:* " + url
                + "\nhttps://example.org/topic#фрагмент\nAnother line\nAn extra line\n#タグ\n2 * 3 and **literal** and \\*escaped*";
        int start = text.indexOf(url);
        int tagStart = text.indexOf(tag);
        TextView body = details.findViewById(R.id.mobile_watch_details_text);
        TextView toggle = details.findViewById(R.id.mobile_watch_details_toggle);

        for (boolean structured : new boolean[] {false, true}) {
            List<MediaDescription.Run> runs = structured ? List.of(
                    new MediaDescription.Run(start, start + url.length(), MediaDescription.ITALIC, url, null, null, -1),
                    new MediaDescription.Run(tagStart, tagStart + tag.length(), MediaDescription.BOLD,
                            "/hashtag/Кириллица", null, null, -1))
                    : List.of();
            panel.bind("zj4rg9i_ZVo", "Video", null, null, null, null, null, null, new MediaDescription(text, runs));
            mHeader.performClick();
            layout(host);
            layout(host);
            assertEquals("Show more", toggle.getText().toString());
            assertDonationAlerts(body, structured, url, destination);
            searched.clear();
            clickDescriptionSpan(body, tag);
            assertEquals(List.of(tag), searched);

            toggle.performClick();
            layout(host);
            assertEquals(View.GONE, toggle.getVisibility());
            assertDonationAlerts(body, structured, url, destination);
            clickDescriptionSpan(body, tag);
            clickDescriptionSpan(body, "#タグ");
            Spanned expanded = (Spanned) body.getText();
            int fragment = expanded.toString().indexOf("#фрагмент");
            assertTrue(fragment > 0);
            for (ClickableSpan span : expanded.getSpans(fragment, fragment + 1, ClickableSpan.class)) span.onClick(body);
            assertEquals(List.of(tag, tag, "#タグ"), searched);
            assertTrue(body.getText().toString().contains("2 * 3 and **literal** and \\*escaped*"));
            panel.close();
        }
    }

    private static void clickDescriptionSpan(TextView body, String label) {
        Spanned text = (Spanned) body.getText();
        int start = text.toString().indexOf(label);
        assertTrue(start >= 0);
        ClickableSpan[] spans = text.getSpans(start, start + label.length(), ClickableSpan.class);
        assertEquals(1, spans.length);
        spans[0].onClick(body);
    }

    private static void assertDonationAlerts(TextView body, boolean structured, String url, Uri[] destination) {
        Spanned text = (Spanned) body.getText();
        String labelUrl = "donationalerts.com/r/creator";
        assertTrue(text.toString().contains("DonationAlerts: " + labelUrl));
        assertFalse(text.toString().contains("*DonationAlerts:*"));
        int label = text.toString().indexOf("DonationAlerts");
        StyleSpan[] emphasis = text.getSpans(label, label + "DonationAlerts".length(), StyleSpan.class);
        assertEquals(1, emphasis.length);
        assertEquals(android.graphics.Typeface.BOLD, emphasis[0].getStyle());
        assertEquals(label, text.getSpanStart(emphasis[0]));
        assertEquals(label + "DonationAlerts:".length(), text.getSpanEnd(emphasis[0]));

        int linkStart = text.toString().indexOf(labelUrl);
        if (structured) {
            StyleSpan[] style = text.getSpans(linkStart, linkStart + labelUrl.length(), StyleSpan.class);
            assertEquals(1, style.length);
            assertEquals(android.graphics.Typeface.ITALIC, style[0].getStyle());
            assertEquals(linkStart, text.getSpanStart(style[0]));
            assertEquals(linkStart + labelUrl.length(), text.getSpanEnd(style[0]));
        }
        ClickableSpan[] links = text.getSpans(linkStart, linkStart + labelUrl.length(), ClickableSpan.class);
        assertEquals(1, links.length);
        assertEquals(linkStart, text.getSpanStart(links[0]));
        assertEquals(linkStart + labelUrl.length(), text.getSpanEnd(links[0]));
        destination[0] = null;
        links[0].onClick(body);
        assertEquals(Uri.parse(url), destination[0]);
    }

    @Test public void URLRoutingRequiresTrustedHostsAndWebSchemes() {
        assertFalse(WatchDescriptionText.hostMatches("notyoutube.com", "youtube.com"));
        assertFalse(WatchDescriptionText.hostMatches("t.me.example.com", "t.me"));
        assertTrue(WatchDescriptionText.hostMatches("www.YouTube.com", "youtube.com"));
        org.junit.Assert.assertNull(WatchDescriptionText.safeWebUrl("https://t.me@example.com/channel"));
        org.junit.Assert.assertNull(WatchDescriptionText.safeWebUrl("https://youtube.com/redirect?q=javascript%3Aalert(1)"));

        assertTrue(WatchDescriptionText.isYouTubeAppLink(Uri.parse("https://www.youtube.com/watch?v=abcdefghijk")));
        assertTrue(WatchDescriptionText.isYouTubeAppLink(Uri.parse("https://www.youtube.com/@creator/videos")));
        Uri post = Uri.parse("https://www.youtube.com/post/UgkxExample");
        assertFalse(WatchDescriptionText.isYouTubeAppLink(post));
        Intent chooser = WatchDescriptionText.externalIntent(mTheme, post);
        Intent target = chooser.getParcelableExtra(Intent.EXTRA_INTENT);
        assertEquals(Intent.ACTION_CHOOSER, chooser.getAction());
        assertEquals(post, target.getData());
        ComponentName router = (ComponentName) chooser.getParcelableArrayExtra(Intent.EXTRA_EXCLUDE_COMPONENTS)[0];
        assertEquals("com.liskovsoft.smartyoutubetv2.tv.ui.main.IntentRouterActivity", router.getClassName());
        assertFalse(WatchDescriptionText.isYouTubeAppLink(Uri.parse("https://youtu.be/abcdefghijk/extra")));
    }

    @Test public void liveStatusUsesWallClockAndOnlyAnActualEndTime() {
        long now = 1_765_000_000_000L;
        LiveBroadcast live = new LiveBroadcast(LiveBroadcast.State.LIVE, now - 105 * 60_000, 0);
        assertEquals("Streaming for 1 h 45 min", WatchLiveStatus.format(mTheme.getResources(), live, now));
        assertEquals("Streaming for 1 h 46 min", WatchLiveStatus.format(mTheme.getResources(), live, now + 60_000));
        LiveBroadcast unknownEnd = WatchLiveStatus.merge(live, new LiveBroadcast(LiveBroadcast.State.ENDED, 0, 0));
        assertEquals("Stream ended", WatchLiveStatus.format(mTheme.getResources(), unknownEnd, now));

        LiveBroadcast ended = WatchLiveStatus.merge(unknownEnd,
                new LiveBroadcast(LiveBroadcast.State.ENDED, live.startTimeMs(), now - 45 * 60_000));
        assertEquals("Stream ended 45 minutes ago", WatchLiveStatus.format(mTheme.getResources(), ended, now));
        assertEquals(ended, WatchLiveStatus.merge(ended, live));
        assertEquals("Stream just ended", WatchLiveStatus.format(mTheme.getResources(),
                new LiveBroadcast(LiveBroadcast.State.ENDED, live.startTimeMs(), now - 10_000), now));
        org.junit.Assert.assertNull(WatchLiveStatus.format(mTheme.getResources(),
                new LiveBroadcast(LiveBroadcast.State.UPCOMING, now + 60_000, 0), now));
        org.junit.Assert.assertNull(WatchLiveStatus.format(mTheme.getResources(), LiveBroadcast.UNKNOWN, now));

        Configuration russian = new Configuration(mTheme.getResources().getConfiguration());
        russian.setLocale(Locale.forLanguageTag("ru"));
        android.content.res.Resources translated = mActivity.createConfigurationContext(russian).getResources();
        assertEquals("Эфир идёт 1 ч 45 мин", WatchLiveStatus.format(translated, live, now));
        assertEquals("Эфир завершился 45 минут назад", WatchLiveStatus.format(translated, ended, now));
        assertEquals("Эфир завершился 22 минуты назад", WatchLiveStatus.format(translated,
                new LiveBroadcast(LiveBroadcast.State.ENDED, live.startTimeMs(), now - 22 * 60_000), now));
    }

    @Test public void completedBroadcastSwitchesAt24HoursAndMarksEstimates() {
        long end = 1_765_000_000_000L;
        long day = 24 * 60 * 60_000L;
        var resources = mTheme.getResources();
        LiveBroadcast exact = new LiveBroadcast(LiveBroadcast.State.ENDED, end - 3_600_000, end);
        assertTrue(WatchLiveStatus.format(resources, exact, end + day - 1).endsWith("ago"));
        String date = java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM,
                resources.getConfiguration().getLocales().get(0)).format(new java.util.Date(end));
        assertEquals(date, WatchLiveStatus.format(resources, exact, end + day));
        LiveBroadcast candidate = new LiveBroadcast(LiveBroadcast.State.UNKNOWN, end - 3_600_000, 0, 3_600_000);
        LiveBroadcast archive = new LiveBroadcast(LiveBroadcast.State.ENDED, 0, 0);
        LiveBroadcast estimate = WatchLiveStatus.merge(candidate, archive);
        assertEquals(end, estimate.displayEndTimeMs(end));
        assertEquals("Stream ended about 45 minutes ago",
                WatchLiveStatus.format(resources, estimate, end + 45 * 60_000));
        assertEquals("≈" + date, WatchLiveStatus.format(resources, estimate, end + day));
        assertEquals(exact, WatchLiveStatus.merge(estimate, exact));
        assertEquals(0, candidate.displayEndTimeMs(end));
        assertEquals(0, estimate.displayEndTimeMs(end - 1));
        assertEquals("22h\nAgo", WatchLiveStatus.detailsDate(resources, exact, end + 22 * 3_600_000L));
        assertTrue(WatchLiveStatus.detailsDate(resources, exact, end + day).matches("[^\\n]+\\n[0-9]{4}"));
        assertTrue(WatchLiveStatus.detailsDate(resources, estimate, end + day).startsWith("≈"));
        long now = java.time.Instant.parse("2026-12-06T12:00:00Z").toEpochMilli();
        java.util.Date archiveDate = WatchLiveStatus.oldArchiveDate(resources, "Streamed live on Dec 3, 2026", now);
        org.junit.Assert.assertNotNull(archiveDate);
        assertTrue(WatchLiveStatus.calendarDate(resources, archiveDate, true).endsWith("\n2026"));
        org.junit.Assert.assertNull(WatchLiveStatus.oldArchiveDate(resources, "Published on Dec 3, 2026", now));
        org.junit.Assert.assertNull(WatchLiveStatus.oldArchiveDate(resources, "Streamed live 3 hours ago", now));
        org.junit.Assert.assertNull(WatchLiveStatus.oldArchiveDate(resources, "Streamed live on Dec 5, 2026", now));
    }

    private static void forceLayout(View view) {
        view.forceLayout();
        if (view instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) forceLayout(group.getChildAt(i));
        }
    }

    private static void layout(View host) {
        forceLayout(host);
        host.measure(View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(460, View.MeasureSpec.EXACTLY));
        host.layout(0, 0, 320, 460);
    }

    private void inflateHeader(float fontScale) {
        Configuration config = new Configuration(mActivity.getResources().getConfiguration());
        config.fontScale = fontScale;
        mTheme = new ContextThemeWrapper(mActivity.createConfigurationContext(config), R.style.Theme_NewTube);
        FrameLayout host = new FrameLayout(mActivity);
        mHeader = LayoutInflater.from(mTheme).inflate(R.layout.mobile_watch_header, host, false);
        host.addView(mHeader);
        mActivity.setContentView(host);
        mTitle = mHeader.findViewById(R.id.mobile_watch_title);
        TextView meta = mHeader.findViewById(R.id.mobile_watch_meta);
        mTitle.setText("She Wasn't Expecting THIS");
        meta.setText("40K views 1 hour ago");
    }

    private void measure(int width) {
        mHeader.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(1200, View.MeasureSpec.AT_MOST));
        mHeader.layout(0, 0, width, mHeader.getMeasuredHeight());
    }

    private void tap(float x, float y) {
        long time = SystemClock.uptimeMillis();
        MotionEvent down = MotionEvent.obtain(time, time, MotionEvent.ACTION_DOWN, x, y, 0);
        MotionEvent up = MotionEvent.obtain(time, time + 20, MotionEvent.ACTION_UP, x, y, 0);
        mHeader.dispatchTouchEvent(down);
        mHeader.dispatchTouchEvent(up);
        down.recycle();
        up.recycle();
        shadowOf(Looper.getMainLooper()).idle();
    }
}
