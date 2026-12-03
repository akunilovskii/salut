package com.newtube.mobile.ui.playback;

import static org.junit.Assert.assertEquals;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.app.Application;
import android.os.Looper;
import android.os.SystemClock;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;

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
public class MiniPlayerControlsTest {
    private Activity mActivity;
    private FrameLayout mCard;

    @Before public void setUp() {
        mActivity = Robolectric.buildActivity(Activity.class).setup().get();
        mActivity.setTheme(R.style.Theme_NewTube);
        mCard = new FrameLayout(mActivity);
        LayoutInflater.from(mActivity).inflate(R.layout.mobile_mini_player_controls, mCard, true);
        MiniPlayerControls.bind(mCard);
        mActivity.setContentView(mCard);
        shadowOf(Looper.getMainLooper()).idle();
        int width = Math.round(198 * mActivity.getResources().getDisplayMetrics().density);
        int height = Math.round(width * 9f / 16);
        mCard.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        mCard.layout(0, 0, width, height);
    }

    @After public void tearDown() {
        mActivity.finish();
    }

    @Test public void invisibleOuterBandsActivateOnlyTheirOwnButtons() {
        int[] clicks = new int[3];
        mCard.setOnClickListener(view -> clicks[2]++);
        mCard.findViewById(R.id.mobile_mini_play_pause).setOnClickListener(view -> clicks[0]++);
        mCard.findViewById(R.id.mobile_mini_close).setOnClickListener(view -> clicks[1]++);
        tap(2, 24);
        tap(46, 24);
        tap(mCard.getWidth() - 2, 24);
        tap(mCard.getWidth() - 46, 24);
        assertEquals(2, clicks[0]);
        assertEquals(2, clicks[1]);
        assertEquals(0, clicks[2]);
        tap(mCard.getWidth() / 2f, mCard.getHeight() / 2f);
        assertEquals(1, clicks[2]);
    }

    private void tap(float x, float y) {
        long now = SystemClock.uptimeMillis();
        MotionEvent down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, x, y, 0);
        MotionEvent up = MotionEvent.obtain(now, now + 10, MotionEvent.ACTION_UP, x, y, 0);
        mCard.dispatchTouchEvent(down);
        mCard.dispatchTouchEvent(up);
        down.recycle();
        up.recycle();
        shadowOf(Looper.getMainLooper()).idle();
    }
}
