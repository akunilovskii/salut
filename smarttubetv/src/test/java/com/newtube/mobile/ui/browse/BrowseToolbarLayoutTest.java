package com.newtube.mobile.ui.browse;

import static org.junit.Assert.assertTrue;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import android.app.Activity;
import android.app.Application;
import android.graphics.Rect;
import android.os.Looper;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.View;
import android.widget.TextView;

import com.liskovsoft.smartyoutubetv2.tv.R;
import com.newtube.mobile.ui.common.PodcastToggle;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, manifest = Config.NONE, application = Application.class, qualifiers = "w411dp-h900dp-mdpi")
@ConscryptMode(ConscryptMode.Mode.OFF)
public class BrowseToolbarLayoutTest {
    @Test
    public void phoneToolbarKeepsTheRequestedOrderAndCompactActionTargets() {
        assertToolbar(411);
    }

    @Test
    @Config(qualifiers = "w320dp-h800dp-mdpi")
    public void narrowToolbarFitsTheWordmarkWithoutOverlappingItsButtons() {
        assertToolbar(320);
    }

    @Test public void toolbarFeedbackCannotSpillOntoAdjacentControls() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        activity.setTheme(R.style.Theme_NewTube);
        activity.setContentView(R.layout.activity_mobile_browse);
        for (int id : new int[] {R.id.mobile_switch_audio, R.id.mobile_feedback_button, R.id.mobile_cast_button,
                R.id.mobile_search_button, R.id.mobile_title_back}) {
            View button = activity.findViewById(id);
            LayerDrawable background = (LayerDrawable) button.getBackground();
            background.setBounds(0, 0, 48, 48);
            RippleDrawable ripple = (RippleDrawable) background.getDrawable(0);
            assertEquals(new Rect(4, 4, 44, 44), ripple.getBounds());
            assertNotNull(ripple.findDrawableByLayerId(android.R.id.mask));
            button.setSelected(true);
            assertEquals(new Rect(4, 4, 44, 44), ripple.getBounds());
        }
        activity.finish();
    }

    @Test
    @Config(qualifiers = "en-rUS-w411dp-h900dp-notnight-mdpi")
    public void lightPodcastToggleShowsEnglishHintOnlyWhenActivated() {
        assertPodcastHint("Podcast mode. Videos play as audio only", R.drawable.ic_mobile_podcast_outlined);
    }

    @Test
    @Config(qualifiers = "ru-rRU-w411dp-h900dp-night-mdpi")
    public void darkPodcastToggleShowsRussianHintOnlyWhenActivated() {
        assertPodcastHint("Режим подкаста. Ролики воспроизводятся без видео", R.drawable.ic_mobile_podcast);
    }

    private void assertPodcastHint(String message, int inactiveIcon) {
        try (var controller = Robolectric.buildActivity(Activity.class).setup()) {
            Activity activity = controller.get();
            activity.setTheme(R.style.Theme_NewTube);
            activity.setContentView(R.layout.activity_mobile_browse);
            PodcastToggle toggle = activity.findViewById(R.id.mobile_podcast_toggle);
            assertFalse(toggle.isSelected());
            assertNull(hintOf(activity));
            assertNull(toggle.getTooltipText());
            assertEquals(activity.getText(R.string.mobile_podcast), toggle.getContentDescription());
            assertFalse(toggle.performLongClick());
            idle(800);
            assertNull(hintOf(activity));
            assertEquals(255, toggle.getImageAlpha());
            assertNull(toggle.getImageTintList());
            assertEquals(inactiveIcon, org.robolectric.Shadows.shadowOf(toggle.getDrawable()).getCreatedFromResId());
            assertEquals(activity.getText(R.string.mobile_podcast_off),
                    androidx.core.view.ViewCompat.getStateDescription(toggle));

            toggle.performClick();
            assertTrue(toggle.isSelected());
            assertEquals(activity.getColor(R.color.mobile_color_cast_active),
                    toggle.getImageTintList().getDefaultColor());
            assertEquals(activity.getText(R.string.mobile_podcast_on),
                    androidx.core.view.ViewCompat.getStateDescription(toggle));
            idle(400);
            assertEquals(message, hintOf(activity).getText().toString().replace('\n', ' '));
            idle(4_000);
            assertNull(hintOf(activity));

            toggle.performClick();
            assertFalse(toggle.isSelected());
            assertNull(hintOf(activity));
            toggle.performClick();
            idle(400);
            assertEquals(message, hintOf(activity).getText().toString().replace('\n', ' '));
            Activity previous = activity;
            controller.recreate();
            idle(400);
            assertNull(hintOf(previous));
            activity = controller.get();
            activity.setTheme(R.style.Theme_NewTube);

            for (int layout : new int[] {R.layout.activity_mobile_browse, R.layout.mobile_search_toolbar,
                    R.layout.activity_mobile_channel, R.layout.activity_mobile_channel_uploads,
                    R.layout.activity_mobile_playback}) {
                activity.setContentView(layout);
                toggle = activity.findViewById(R.id.mobile_podcast_toggle);
                assertTrue("Saved selection on layout " + layout, toggle.isSelected());
                assertNull(hintOf(activity));
            }
            assertEquals(activity.getColor(R.color.mobile_player_cast_active),
                    toggle.getImageTintList().getDefaultColor());
            toggle.performClick();
            assertFalse(toggle.isSelected());
            assertNull(hintOf(activity));
        }
    }

    private static TextView hintOf(Activity activity) {
        return activity.findViewById(com.google.android.material.R.id.snackbar_text);
    }

    private static void idle(long millis) {
        org.robolectric.Shadows.shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(millis));
    }

    private static int centerX(View view) {
        return view.getLeft() + view.getWidth() / 2;
    }

    private void assertToolbar(int width) {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        activity.setTheme(R.style.Theme_NewTube);
        activity.setContentView(R.layout.activity_mobile_browse);
        new BrowseTopBar(activity, () -> { }).show(false, null);
        View root = activity.findViewById(R.id.mobile_browse_root);
        root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, width, 800);
        TextView title = activity.findViewById(R.id.mobile_title_bar);
        int edge = title.getRight();
        for (int id : new int[] {R.id.mobile_podcast_toggle, R.id.mobile_switch_audio,
                R.id.mobile_feedback_button, R.id.mobile_cast_button, R.id.mobile_search_button,
                R.id.mobile_you_button_container}) {
            View button = activity.findViewById(id);
            assertTrue("Overlapping toolbar button " + id, button.getLeft() >= edge);
            assertTrue("Small toolbar touch target " + id, button.getWidth() >= 40);
            edge = button.getRight();
        }
        assertTrue(edge <= width);
        View podcast = activity.findViewById(R.id.mobile_podcast_toggle);
        View switchAudio = activity.findViewById(R.id.mobile_switch_audio);
        View feedback = activity.findViewById(R.id.mobile_feedback_button);
        View cast = activity.findViewById(R.id.mobile_cast_button);
        int actionSpacing = centerX(cast) - centerX(feedback);
        assertEquals(actionSpacing, centerX(switchAudio) - centerX(podcast));
        assertEquals(actionSpacing, centerX(feedback) - centerX(switchAudio));

        switchAudio.setVisibility(View.GONE);
        root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, width, 800);
        assertEquals(actionSpacing, centerX(feedback) - centerX(podcast));
        int wordmarkWidth = title.getCompoundDrawablesRelative()[0].getBounds().width();
        assertTrue(wordmarkWidth > 0);
        assertTrue("Wordmark was clipped", wordmarkWidth <= title.getWidth()
                - title.getPaddingStart() - title.getPaddingEnd());
        activity.finish();
    }
}
