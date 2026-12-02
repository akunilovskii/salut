package com.newtube.mobile.ui.browse;

import static org.junit.Assert.assertTrue;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;

import android.app.Activity;
import android.app.Application;
import android.os.Looper;
import android.widget.TextView;
import android.widget.PopupWindow;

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
    @Config(qualifiers = "en-rUS-w411dp-h900dp-notnight-mdpi")
    public void lightPodcastToggleShowsEnglishHintOnlyWhenActivated() throws Exception {
        assertPodcastHint("Podcast mode. Videos play as audio only", R.drawable.ic_mobile_podcast_outlined);
    }

    private void assertPodcastHint(String message, int inactiveIcon) throws Exception {
        try (var controller = Robolectric.buildActivity(Activity.class).setup()) {
            Activity activity = controller.get();
            activity.setTheme(R.style.Theme_NewTube);
            activity.setContentView(R.layout.activity_mobile_browse);
            PodcastToggle toggle = activity.findViewById(R.id.mobile_podcast_toggle);
            assertFalse(toggle.isSelected());
            assertNull(hintOf(toggle));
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
            assertTrue(hintOf(toggle).isShowing());
            assertEquals(message, ((TextView) hintOf(toggle).getContentView()).getText().toString());
            org.robolectric.Shadows.shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(4));
            assertNull(hintOf(toggle));

            toggle.performClick();
            assertFalse(toggle.isSelected());
            assertNull(hintOf(toggle));
            toggle.performClick();
            assertTrue(hintOf(toggle).isShowing());
            PodcastToggle previous = toggle;
            controller.recreate();
            assertNull(hintOf(previous));
            activity = controller.get();
            activity.setTheme(R.style.Theme_NewTube);

            for (int layout : new int[] {R.layout.activity_mobile_browse, R.layout.mobile_search_toolbar,
                    R.layout.activity_mobile_channel, R.layout.activity_mobile_channel_uploads,
                    R.layout.activity_mobile_playback}) {
                activity.setContentView(layout);
                toggle = activity.findViewById(R.id.mobile_podcast_toggle);
                assertTrue("Saved selection on layout " + layout, toggle.isSelected());
                assertNull(hintOf(toggle));
            }
            assertEquals(activity.getColor(R.color.mobile_player_cast_active),
                    toggle.getImageTintList().getDefaultColor());
            toggle.performClick();
            assertFalse(toggle.isSelected());
            assertNull(hintOf(toggle));
        }
    }

    private static PopupWindow hintOf(PodcastToggle toggle) throws ReflectiveOperationException {
        var field = PodcastToggle.class.getDeclaredField("mHint");
        field.setAccessible(true);
        return (PopupWindow) field.get(toggle);
    }

}
