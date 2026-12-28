package com.newtube.mobile.ui.posts;

import android.app.Application;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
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

    @Test public void pollRowsExposeTextAndSelectionWithoutClickableControls() {
        LinearLayout row = new LinearLayout(RuntimeEnvironment.getApplication());
        PostAdapter.Card card = new PostAdapter.Card(row);
        card.poll(new com.liskovsoft.youtubeapi.browse.v2.PostPoll(com.google.gson.JsonParser.parseString(
                "{\"choices\":[{\"text\":\"One\",\"isSelected\":true,\"votePercentage\":\"42%\"},{\"text\":\"Two\"}],\"totalVotes\":\"17 votes\"}")));
        LinearLayout chosen = (LinearLayout) row.getChildAt(0);
        assertTrue(chosen.isSelected());
        assertTrue(chosen.getContentDescription().toString().contains("42%"));
        assertTrue(chosen.getBackground() instanceof LayerDrawable);
        assertEquals(4200, ((LayerDrawable) chosen.getBackground()).getDrawable(0).getLevel());
        LinearLayout other = (LinearLayout) row.getChildAt(1);
        assertTrue(other.getBackground() instanceof GradientDrawable);
        assertEquals("Two", ((TextView) other.getChildAt(0)).getText().toString());
        assertEquals("17 votes", ((TextView) row.getChildAt(2)).getText().toString());
        assertEquals(row.getResources().getString(R.string.post_poll_partial), ((TextView) row.getChildAt(3)).getText());
        int width = card.dp(340);
        row.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        row.layout(0, 0, width, row.getMeasuredHeight());
        assertEquals(width - 2 * card.dp(12), chosen.getWidth());
        assertEquals(card.dp(12), chosen.getPaddingStart());
        assertTrue(chosen.getHeight() >= card.dp(42));
        assertEquals(card.dp(6), other.getTop() - chosen.getBottom());
        assertEquals(2, chosen.getChildCount());
        assertEquals("42%", ((TextView) chosen.getChildAt(1)).getText().toString());
        for (int i = 0; i < row.getChildCount(); i++) {
            View line = row.getChildAt(i);
            assertFalse(line.isClickable());
            assertFalse(line.hasOnClickListeners());
            assertFalse(line.performClick());
            if (i >= 2) assertNull(line.getBackground());
        }
        row.removeAllViews();
        card.poll(new com.liskovsoft.youtubeapi.browse.v2.PostPoll(com.google.gson.JsonParser.parseString(
                "{\"choices\":[{\"text\":\"Only\",\"selectServiceEndpoint\":{\"signInEndpoint\":{}}}]}")));
        assertEquals(row.getResources().getString(R.string.post_poll_missing), ((TextView) row.getChildAt(1)).getText());
        assertTrue(row.getChildAt(0).getBackground() instanceof GradientDrawable);
        assertFalse(row.getChildAt(0).isClickable());
        row.removeAllViews();
        card.poll(new com.liskovsoft.youtubeapi.browse.v2.PostPoll(com.google.gson.JsonParser.parseString(
                "{\"choices\":[{\"text\":\"A long answer that must wrap on a narrow phone without clipping the reported total\",\"voteCount\":42}]}")));
        row.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        LinearLayout countOnly = (LinearLayout) row.getChildAt(0);
        assertEquals(1, row.getChildCount());
        assertTrue(countOnly.getBackground() instanceof GradientDrawable);
        assertTrue(((TextView) countOnly.getChildAt(0)).getLineCount() > 1);
        assertTrue(countOnly.getMeasuredHeight() > card.dp(42));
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
