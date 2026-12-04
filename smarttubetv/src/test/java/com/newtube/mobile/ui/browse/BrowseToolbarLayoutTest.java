package com.newtube.mobile.ui.browse;

import static org.junit.Assert.assertTrue;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;

import android.app.Activity;
import android.app.Application;
import android.os.Looper;
import android.widget.TextView;

import com.liskovsoft.smartyoutubetv2.tv.R;
import com.newtube.mobile.player.PodcastMode;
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
    @Config(qualifiers = "en-rUS-w411dp-h900dp-notnight-mdpi")
    public void lightPodcastToggleShowsEnglishHintOnlyWhenActivated() {
        assertPodcastHint("Podcast mode. Videos play as audio only", R.drawable.ic_mobile_podcast_outlined);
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

            for (int layout : new int[] {R.layout.mobile_search_toolbar, R.layout.activity_mobile_channel,
                    R.layout.activity_mobile_channel_uploads, R.layout.activity_mobile_playback}) {
                activity.setContentView(layout);
                assertNull("Podcast control on layout " + layout, activity.findViewById(R.id.mobile_podcast_toggle));
                assertTrue(PodcastMode.isEnabled(activity));
                assertNull(hintOf(activity));
            }

            activity.setContentView(R.layout.activity_mobile_browse);
            toggle = activity.findViewById(R.id.mobile_podcast_toggle);
            assertTrue(toggle.isSelected());
            assertNull(hintOf(activity));
            assertEquals(activity.getColor(R.color.mobile_color_cast_active),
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

}
