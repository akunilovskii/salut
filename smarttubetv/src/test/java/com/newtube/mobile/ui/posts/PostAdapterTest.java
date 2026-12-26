package com.newtube.mobile.ui.posts;

import android.app.Application;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.liskovsoft.smartyoutubetv2.tv.R;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;
import org.robolectric.annotation.GraphicsMode;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class PostAdapterTest {
    private TextView bind(String text, PostAdapter.State state) {
        LinearLayout row = new LinearLayout(RuntimeEnvironment.getApplication());
        new PostAdapter.Card(row).body(text, state);
        int width = Math.round(360 * row.getResources().getDisplayMetrics().density);
        row.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        row.layout(0, 0, width, row.getMeasuredHeight());
        return (TextView) row.getChildAt(0);
    }

    @Test public void tapRestoresPreviewBeforeAndAfterRebindingWithoutMovingGallery() {
        String full = "First line\nSecond line\nThird line";
        PostAdapter.State state = new PostAdapter.State();
        state.page = 2;
        TextView body = bind(full, state);
        String preview = body.getText().toString();
        assertTrue(preview.endsWith(body.getResources().getString(R.string.posts_expand)));
        assertTrue(body.performClick());
        assertEquals(full, body.getText().toString());
        assertTrue(body.performClick());
        assertEquals(preview, body.getText().toString());
        assertTrue(body.performClick());
        body = bind(full, state);
        assertEquals(full, body.getText().toString());
        assertTrue(body.performClick());
        assertEquals(2, body.getMaxLines());
        assertEquals(preview, body.getText().toString());
        assertEquals(2, state.page);
        assertFalse(bind("One\nTwo", new PostAdapter.State()).isClickable());
    }
}
