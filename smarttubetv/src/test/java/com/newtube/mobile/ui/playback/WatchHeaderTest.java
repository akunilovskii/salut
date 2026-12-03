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
