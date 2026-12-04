package com.newtube.mobile.ui.playback;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.content.res.Configuration;
import android.os.Looper;
import android.os.SystemClock;
import android.view.ContextThemeWrapper;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;

import com.liskovsoft.smartyoutubetv2.tv.R;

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
    private Activity mActivity;
    private View mHeader;
    private TextView mTitle;
    private TextView mMeta;

    @Before public void setUp() {
        mActivity = Robolectric.buildActivity(Activity.class).setup().get();
        inflateHeader(1f);
    }

    @After public void tearDown() { mActivity.finish(); }

    @Test public void titleMetadataMoreAndPaddingRouteToOneClickAction() {
        measure(411);
        int[] clicks = {0};
        mHeader.setOnClickListener(view -> clicks[0]++);
        View titleRow = mHeader.findViewById(R.id.mobile_watch_title_row);
        tap(titleRow.getLeft() + mTitle.getLeft() + 10,
                titleRow.getTop() + mTitle.getTop() + mTitle.getHeight() / 2f);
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
        assertEquals(View.GONE, mHeader.findViewById(R.id.mobile_watch_collapse).getVisibility());
        assertTrue(mHeader.getHeight() >= 48);
    }

    @Test public void expandedCloseIsAnIndependentTargetBesideTheFirstTitleLine() {
        mTitle.setSingleLine(false);
        mTitle.setMaxLines(Integer.MAX_VALUE);
        mTitle.setText("A long video title that wraps onto several lines on a narrow phone display");
        View titleRow = mHeader.findViewById(R.id.mobile_watch_title_row);
        View close = mHeader.findViewById(R.id.mobile_watch_collapse);
        mHeader.findViewById(R.id.mobile_watch_expand).setVisibility(View.GONE);
        close.setVisibility(View.VISIBLE);
        int[] clicks = {0, 0};
        mHeader.setOnClickListener(view -> clicks[0]++);
        close.setOnClickListener(view -> clicks[1]++);

        measure(240);

        assertTrue(mTitle.getLineCount() > 1);
        assertEquals(48, close.getWidth());
        assertEquals(48, close.getHeight());
        assertEquals("Collapse description", close.getContentDescription());
        float firstLineCenter = mTitle.getTop() + mTitle.getTotalPaddingTop()
                + (mTitle.getLayout().getLineTop(0) + mTitle.getLayout().getLineBottom(0)) / 2f;
        assertEquals(firstLineCenter, close.getTop() + close.getHeight() / 2f, 4f);
        tap(titleRow.getLeft() + close.getLeft() + close.getWidth() - 1,
                titleRow.getTop() + close.getTop() + 1);
        assertEquals(0, clicks[0]);
        assertEquals(1, clicks[1]);
    }

    private void inflateHeader(float fontScale) {
        Configuration config = new Configuration(mActivity.getResources().getConfiguration());
        config.fontScale = fontScale;
        Context context = new ContextThemeWrapper(mActivity.createConfigurationContext(config), R.style.Theme_NewTube);
        FrameLayout host = new FrameLayout(mActivity);
        mHeader = LayoutInflater.from(context).inflate(R.layout.mobile_watch_header, host, false);
        host.addView(mHeader);
        mActivity.setContentView(host);
        mTitle = mHeader.findViewById(R.id.mobile_watch_title);
        mMeta = mHeader.findViewById(R.id.mobile_watch_meta);
        mTitle.setText("She Wasn't Expecting THIS");
        mMeta.setText("40K views · 1 hour ago");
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
