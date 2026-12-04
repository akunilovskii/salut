package com.newtube.mobile.ui.browse;

import static org.junit.Assert.assertTrue;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;

import android.app.Activity;
import android.app.Application;
import android.os.Looper;
import android.view.View;
import android.view.animation.Transformation;
import android.widget.TextView;

import androidx.core.view.ViewCompat;

import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup;
import com.liskovsoft.mediaserviceinterfaces.data.MediaItem;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.BrowseSection;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.SettingsGroup;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.VideoGroup;
import com.liskovsoft.smartyoutubetv2.common.app.models.errors.ErrorFragmentData;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.BrowsePresenter;
import com.liskovsoft.smartyoutubetv2.common.app.views.BrowseView;
import com.liskovsoft.smartyoutubetv2.tv.R;
import com.newtube.mobile.player.PodcastMode;
import com.newtube.mobile.ui.common.HapticSwipeRefreshLayout;
import com.newtube.mobile.ui.common.PodcastToggle;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;
import org.robolectric.util.ReflectionHelpers;

import java.lang.reflect.Array;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import io.reactivex.rxjava3.core.Observable;
import io.reactivex.rxjava3.subjects.PublishSubject;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, manifest = Config.NONE, application = Application.class, qualifiers = "w411dp-h900dp-mdpi")
@ConscryptMode(ConscryptMode.Mode.OFF)
public class BrowseToolbarLayoutTest {
    @Test
    @Config(qualifiers = "en-rUS-w411dp-h900dp-notnight-mdpi")
    public void lightPodcastToggleShowsEnglishHintOnlyWhenActivated() {
        assertPodcastHint("Podcast mode. Videos play as audio only", R.drawable.ic_mobile_podcast_outlined);
    }

    @Test
    public void refreshIndicatorFollowsPullAndSettlesBelowVisibleHeader() {
        try (var controller = Robolectric.buildActivity(RefreshActivity.class).setup()) {
            RefreshActivity activity = controller.get();
            activity.setTheme(R.style.Theme_NewTube);
            activity.setContentView(R.layout.activity_mobile_browse);
            HapticSwipeRefreshLayout swipe = activity.findViewById(R.id.mobile_content_swipe);
            View grid = activity.findViewById(R.id.mobile_content_grid);
            View frame = activity.findViewById(R.id.mobile_top_bar_frame);
            View bar = activity.findViewById(R.id.mobile_top_bar);
            View scrim = activity.findViewById(R.id.mobile_status_scrim);
            View spinner = swipe.getChildAt(swipe.getChildAt(0) == grid ? 1 : 0);
            ((android.view.ViewGroup.MarginLayoutParams) frame.getLayoutParams()).topMargin = 24;
            scrim.getLayoutParams().height = 24;
            BrowseRefreshIndicator indicator = new BrowseRefreshIndicator(swipe, grid, frame, bar, scrim);

            View root = activity.findViewById(R.id.mobile_browse_root);
            root.measure(View.MeasureSpec.makeMeasureSpec(411, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(900, View.MeasureSpec.EXACTLY));
            root.layout(0, 0, 411, 900);
            int expanded = frame.getBottom();
            assertTrue(expanded > scrim.getBottom());
            assertFalse(swipe.isRefreshing());
            assertEquals(View.GONE, spinner.getVisibility());

            BrowsePresenter presenter = ReflectionHelpers.callConstructor(BrowsePresenter.class,
                    ReflectionHelpers.ClassParameter.from(android.content.Context.class, activity));
            presenter.setView(activity);
            indicator.bindRefresh(done -> presenter.refresh(false, done));

            swipe.onNestedScrollAccepted(grid, grid, ViewCompat.SCROLL_AXIS_VERTICAL);
            swipe.onNestedScroll(grid, 0, 0, 0, -16);
            float firstTop = spinner.getY();
            swipe.onNestedScroll(grid, 0, 0, 0, -16);
            assertTrue(spinner.getY() > firstTop);
            assertTrue(spinner.getY() + spinner.getHeight() * (1 - spinner.getScaleY()) / 2 >= expanded);
            swipe.onStopNestedScroll(grid);
            assertFalse(swipe.isRefreshing());
            finishSpinnerAnimation(spinner);
            assertEquals(0f, spinner.getScaleY(), 0f);

            bar.setTranslationY(-expanded);
            indicator.updateAnchor();
            swipe.onNestedScrollAccepted(grid, grid, ViewCompat.SCROLL_AXIS_VERTICAL);
            swipe.onNestedScroll(grid, 0, 0, 0, -90);
            float pulledTop = spinner.getY();
            swipe.onStopNestedScroll(grid);
            assertTrue(swipe.isRefreshing());
            finishSpinnerAnimation(spinner);
            assertTrue(spinner.getY() < pulledTop);
            assertEquals(scrim.getBottom() + 12f, spinner.getY(), 0f);

            bar.setTranslationY(0);
            indicator.updateAnchor();
            assertTrue(swipe.isRefreshing());
            assertEquals(expanded + 12f, spinner.getY(), 0f);

            // Dispatch the same native end callback that invokes OnRefreshListener. No section
            // has been selected, so refresh(false) has no progress or data callback to send.
            ReflectionHelpers.callInstanceMethod(spinner, "onAnimationEnd");
            idle(1);
            assertFalse(swipe.isRefreshing());
            assertSpinnerRetreated(spinner);

            int sectionId = MediaGroup.TYPE_HOME;
            ReflectionHelpers.setField(presenter, "mCurrentSection",
                    new BrowseSection(sectionId, "Home", BrowseSection.TYPE_ROW, 0, false));
            Map<Integer, Observable<List<MediaGroup>>> rowSources = ReflectionHelpers.getField(presenter, "mRowMapping");
            PublishSubject<List<MediaGroup>> request = PublishSubject.create();
            rowSources.put(sectionId, request);

            swipe.onNestedScrollAccepted(grid, grid, ViewCompat.SCROLL_AXIS_VERTICAL);
            swipe.onNestedScroll(grid, 0, 0, 0, -90);
            swipe.onStopNestedScroll(grid);
            finishSpinnerAnimation(spinner);
            ReflectionHelpers.callInstanceMethod(spinner, "onAnimationEnd");
            assertTrue(request.hasObservers());
            indicator.clearTapFeedback(); // an unrelated progress callback while the feed is loading
            assertTrue(swipe.isRefreshing());

            MediaItem card = (MediaItem) Proxy.newProxyInstance(MediaItem.class.getClassLoader(),
                    new Class<?>[] {MediaItem.class}, (proxy, method, args) -> switch (method.getName()) {
                        case "getTitle" -> "First Home card";
                        case "getVideoId" -> "home-card";
                        default -> method.getReturnType().isPrimitive()
                                ? Array.get(Array.newInstance(method.getReturnType(), 1), 0) : null;
                    });
            MediaGroup result = (MediaGroup) Proxy.newProxyInstance(MediaGroup.class.getClassLoader(),
                    new Class<?>[] {MediaGroup.class}, (proxy, method, args) -> switch (method.getName()) {
                        case "getTitle" -> "Home";
                        case "getType" -> sectionId;
                        case "getMediaItems" -> List.of(card);
                        case "isEmpty" -> false;
                        default -> null;
                    });
            request.onNext(new ArrayList<>(List.of(result)));
            assertEquals(1, activity.mLoadedCards);
            assertTrue(request.hasObservers()); // Home can stay subscribed after its first page.
            idle(1);
            assertFalse(swipe.isRefreshing());
            assertSpinnerRetreated(spinner);
            request.onComplete();

            // A fresh Home response can also arrive inside AndroidX's OnRefreshListener.
            rowSources.put(sectionId, Observable.just(new ArrayList<>(List.of(result))));
            swipe.onNestedScrollAccepted(grid, grid, ViewCompat.SCROLL_AXIS_VERTICAL);
            swipe.onNestedScroll(grid, 0, 0, 0, -90);
            swipe.onStopNestedScroll(grid);
            finishSpinnerAnimation(spinner);
            ReflectionHelpers.callInstanceMethod(spinner, "onAnimationEnd");
            assertEquals(2, activity.mLoadedCards);
            assertTrue(swipe.isRefreshing()); // Retreat must wait for the native callback to return.
            idle(1);
            assertFalse(swipe.isRefreshing());
            assertSpinnerRetreated(spinner);
        }
    }

    public static class RefreshActivity extends Activity implements BrowseView {
        int mLoadedCards;

        @Override public void addSection(int index, BrowseSection section) {}
        @Override public void removeSection(BrowseSection section) {}
        @Override public void removeAllSections() {}
        @Override public void selectSection(int index, boolean focusOnContent) {}
        @Override public void updateSection(VideoGroup group) {
            mLoadedCards += group.getVideos().size();
        }
        @Override public void updateSection(SettingsGroup group) {}
        @Override public void clearSection(BrowseSection section) {}
        @Override public void selectSectionItem(int index) {}
        @Override public void selectSectionItem(Video item) {}
        @Override public void showError(ErrorFragmentData error) {}
        @Override public void showProgressBar(boolean show) {}
        @Override public boolean isProgressBarShowing() { return false; }
        @Override public void focusOnContent() {}
        @Override public boolean isEmpty() { return false; }
        @Override public void updateBadge() {}
    }

    private static void assertSpinnerRetreated(View spinner) {
        // An attached window may already have delivered the retreat during the looper advance.
        if (spinner.getAnimation() != null) {
            finishSpinnerAnimation(spinner);
            ReflectionHelpers.callInstanceMethod(spinner, "onAnimationEnd");
        }
        assertEquals(View.GONE, spinner.getVisibility());
    }

    private static void finishSpinnerAnimation(View spinner) {
        var animation = spinner.getAnimation();
        animation.setStartTime(0);
        animation.getTransformation(animation.getDuration(), new Transformation());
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
