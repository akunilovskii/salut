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
import android.widget.FrameLayout;
import android.widget.TextView;

import androidx.activity.ComponentActivity;
import androidx.core.widget.NestedScrollView;

import com.liskovsoft.mediaserviceinterfaces.data.MediaDescription;
import com.liskovsoft.smartyoutubetv2.tv.R;

import java.util.List;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;
import org.robolectric.annotation.GraphicsMode;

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
            @Override public void openUrl(Uri url) { destination[0] = url; }
        });
        String text = "🎬 Intro 1:23\n\nTelegram\nLine four\nLine five\nLine six\nLong body\n".repeat(4);
        int word = text.indexOf("Telegram");
        MediaDescription description = new MediaDescription(text, List.of(
                new MediaDescription.Run(word, word + 8, MediaDescription.BOLD,
                        "https://www.youtube.com/redirect?q=https%3A%2F%2Ft.me%2Fcreator", null, null, -1)));
        panel.bind("abcdefghijk", "A long title that wraps onto multiple lines at phone width",
                "Creator", null, null, "5 likes", null, "Dec 4, 2026", description);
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
        assertTrue(detailsScroll.getTop() >= close.getBottom());
        assertEquals(View.GONE, details.findViewById(R.id.mobile_watch_details_views).getVisibility());
        assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS, page.getImportantForAccessibility());
        assertEquals("Show more", toggle.getText().toString());
        assertTrue(body.getText().toString().endsWith("…"));
        assertTrue(body.getLineCount() <= 4);

        Spanned preview = (Spanned) body.getText();
        assertEquals(1, preview.getSpans(0, preview.length(), ImageSpan.class).length);
        assertEquals(1, preview.getSpans(0, preview.length(), StyleSpan.class).length);
        for (ClickableSpan link : preview.getSpans(0, preview.length(), ClickableSpan.class)) link.onClick(body);
        assertEquals(83_000L, seekMs[0]);
        assertEquals("https://t.me/creator", destination[0].toString());

        toggle.performClick();
        layout(host);
        assertEquals("Collapse text", toggle.getText().toString());
        assertTrue(body.getText().toString().contains("Line six"));
        detailsScroll.scrollTo(0, 140);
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

    private static void layout(View host) {
        host.forceLayout();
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
        meta.setText("40K views · 1 hour ago");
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
