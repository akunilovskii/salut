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
import android.widget.ImageButton;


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
public class PlayerTransportAppearanceTest {
    private Activity mActivity;
    private View mTransport;

    @Before public void setUp() {
        mActivity = Robolectric.buildActivity(Activity.class).setup().get();
        mActivity.setTheme(R.style.Theme_NewTube);
        FrameLayout host = new FrameLayout(mActivity);
        mTransport = LayoutInflater.from(mActivity).inflate(R.layout.mobile_player_transport, host, false);
        PlayerTransportTouchTargets.bind(mTransport);
        host.addView(mTransport);
        mActivity.setContentView(host);
        shadowOf(Looper.getMainLooper()).idle();
        host.measure(View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(180, View.MeasureSpec.EXACTLY));
        host.layout(0, 0, 320, 180);
    }

    @After public void tearDown() {
        mActivity.finish();
    }

    @Test public void outerTouchBandsWorkWithoutMakingTheGapsClickable() {
        int[] clicks = new int[1];
        for (int id : new int[] {R.id.mobile_player_previous, R.id.mobile_player_play_pause, R.id.mobile_player_next}) {
            mTransport.findViewById(id).setOnClickListener(view -> clicks[0]++);
        }
        View center = mTransport.findViewById(R.id.mobile_player_center_touch_area);
        View next = mTransport.findViewById(R.id.mobile_player_next_touch_area);
        tap(1, 40);
        tap(center.getLeft() + 1, 40);
        tap(next.getRight() - 1, 40);
        assertEquals(3, clicks[0]);
        tap(center.getLeft() - 12, 40);
        assertEquals(3, clicks[0]);
    }

    @Test public void outerTouchBandRespectsDisabledAndNonClickableButtons() {
        int[] clicks = new int[1];
        View center = mTransport.findViewById(R.id.mobile_player_center_touch_area);
        ImageButton button = mTransport.findViewById(R.id.mobile_player_play_pause);
        button.setOnClickListener(view -> clicks[0]++);
        button.setEnabled(false);
        tap(center.getLeft() + 1, 40);
        button.setEnabled(true);
        button.setClickable(false);
        tap(center.getLeft() + 1, 40);
        assertEquals(0, clicks[0]);
    }

    private void tap(float x, float y) {
        long now = SystemClock.uptimeMillis();
        MotionEvent down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, x, y, 0);
        MotionEvent up = MotionEvent.obtain(now, now + 10, MotionEvent.ACTION_UP, x, y, 0);
        mTransport.dispatchTouchEvent(down);
        mTransport.dispatchTouchEvent(up);
        down.recycle();
        up.recycle();
        shadowOf(Looper.getMainLooper()).idle();
    }
}
