package com.newtube.mobile.ui.browse;

import static org.junit.Assert.assertTrue;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;

import android.app.Activity;
import android.app.Application;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.Transformation;
import android.widget.TextView;

import androidx.core.view.ViewCompat;
import androidx.recyclerview.widget.AsyncDifferConfig;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.ListAdapter;
import androidx.recyclerview.widget.RecyclerView;

import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup;
import com.liskovsoft.mediaserviceinterfaces.data.MediaItem;
import com.liskovsoft.mediaserviceinterfaces.data.VideoCardInfo;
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
import java.util.ArrayDeque;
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
    public void videoCardFooterKeepsTheCompleteViewCountAndUsesAnIconOnlyForKnownLabels() {
        try (var controller = Robolectric.buildActivity(Activity.class).setup()) {
            Activity activity = controller.get();
            activity.setTheme(R.style.Theme_NewTube);
            View card = activity.getLayoutInflater().inflate(R.layout.item_video_card, null);
            TextView meta = card.findViewById(R.id.video_meta);
            TextView channel = card.findViewById(R.id.video_channel_name);
            VideoCardFooter footer = new VideoCardFooter(card);
            Video video = Video.from("video");
            String[][] examples = {
                    {"1 Tr lượt xem", "1 Tr", "1 triệu lượt xem"},
                    {"2 million views", "2 million", "2 million views"},
                    {"1.2万回視聴", "1.2万", "1.2万回視聴"},
                    {"1 MegaX views", null, null},
                    {"2 months ago", null, null}
            };
            for (String[] example : examples) {
                video.cardInfo = new VideoCardInfo(null, null, example[0], example[2], null);
                footer.bind(video);
                boolean icon = meta.getCompoundDrawablesRelative()[0] != null;
                assertEquals(example[0], example[1] != null, icon);
                assertEquals(example[1] == null ? example[0] : example[1], meta.getText().toString());
                assertEquals(example[2], meta.getContentDescription());
            }

            video.cardInfo = null;
            for (String[] example : new String[][] {
                    {"Anton Petrov", "19K", "3h ago"},
                    {"Weights & Wonders", "331K", "2d ago"}
            }) {
                video.secondTitle = String.join("  \u00a0  ", example);
                footer.bind(video);
                assertEquals(View.VISIBLE, channel.getVisibility());
                assertEquals(example[0], channel.getText().toString());
                assertEquals(example[1] + " • " + example[2], meta.getText().toString());
                assertEquals(example[1] + " views • " + example[2], meta.getContentDescription().toString());
                assertTrue(meta.getCompoundDrawablesRelative()[0] != null);
            }

            video.cardInfo = new VideoCardInfo("Structured channel", "@canonical", "1.2K views",
                    "1.2 thousand views", "1 week ago");
            footer.bind(video);
            assertEquals("@canonical", channel.getText().toString());
            assertEquals("1.2K • 1 week ago", meta.getText().toString());
            assertEquals("1.2 thousand views • 1 week ago", meta.getContentDescription().toString());

            video.cardInfo = new VideoCardInfo(null, null, null, null, "3h ago");
            footer.bind(video);
            assertEquals(View.GONE, channel.getVisibility());
            assertEquals("3h ago", meta.getText().toString());
            assertNull(meta.getCompoundDrawablesRelative()[0]);
            assertNull(meta.getContentDescription());

            video.cardInfo = null;
            video.secondTitle = "Anton Petrov  \u00a0  3h ago";
            footer.bind(video);
            assertEquals("Anton Petrov", channel.getText().toString());
            assertEquals("3h ago", meta.getText().toString());
            assertNull(meta.getCompoundDrawablesRelative()[0]);

            video.secondTitle = "Anton Petrov  \u00a0  03.12.2026  \u00a0  3h ago";
            footer.bind(video);
            assertEquals("Anton Petrov", channel.getText().toString());
            assertEquals("3h ago", meta.getText().toString());
            assertNull(meta.getCompoundDrawablesRelative()[0]);

            video.secondTitle = "93:14  \u00a0  Yesterday";
            footer.bind(video);
            assertEquals(View.GONE, channel.getVisibility());
            assertEquals(View.GONE, meta.getVisibility());
            assertNull(meta.getCompoundDrawablesRelative()[0]);

            video.isLive = true;
            video.secondTitle = "Live channel  \u00a0  255 watching now  \u00a0  ";
            footer.bind(video);
            assertEquals("Live channel", channel.getText().toString());
            assertEquals("255 watching now", meta.getText().toString());
            assertNull(meta.getCompoundDrawablesRelative()[0]);
        }
    }

    @Test
    public void playlistRowRestoresSeparateMetadataAndKeepsTheLegacySubtitleWhenRebound() {
        try (var controller = Robolectric.buildActivity(Activity.class).setup()) {
            Activity activity = controller.get();
            activity.setTheme(R.style.Theme_NewTube);
            View row = activity.getLayoutInflater().inflate(R.layout.item_mobile_related_video, null);
            TextView channel = row.findViewById(R.id.related_channel);
            TextView stats = row.findViewById(R.id.related_subtitle);
            var holder = new com.newtube.mobile.ui.playback.RelatedVideoAdapter.RelatedViewHolder(row, null, null, 0);
            Video video = Video.from("video");
            video.secondTitle = "Artist  \u00a0  21K  \u00a0  4h ago";

            holder.bind(video, false, true);
            assertEquals("Artist", channel.getText().toString());
            assertEquals("21K • 4h ago", stats.getText().toString());
            assertTrue(stats.getCompoundDrawablesRelative()[0] != null);

            holder.bind(video, false);
            assertEquals(View.GONE, channel.getVisibility());
            assertEquals(video.secondTitle, stats.getText().toString());
            assertNull(stats.getCompoundDrawablesRelative()[0]);

            video.secondTitle = "Канал  \u00a0  1 день назад";
            holder.bind(video, false, true);
            assertEquals("Канал", channel.getText().toString());
            assertEquals("1 день назад", stats.getText().toString());
            assertNull(stats.getCompoundDrawablesRelative()[0]);
        }
    }

    @Test
    public void videoFooterUsesStatsWhenTheVideoTileOpensAPlaylist() {
        try (var controller = Robolectric.buildActivity(Activity.class).setup()) {
            Activity activity = controller.get();
            activity.setTheme(R.style.Theme_NewTube);
            View card = activity.getLayoutInflater().inflate(R.layout.item_video_card, null);
            TextView channel = card.findViewById(R.id.video_channel_name);
            TextView meta = card.findViewById(R.id.video_meta);
            VideoCardFooter footer = new VideoCardFooter(card);
            Video video = Video.from("video");
            video.videoId = null;
            video.playlistId = "radio";
            video.itemType = MediaItem.TYPE_VIDEO;
            video.cardInfo = new VideoCardInfo("Artist", null, "21K", "21 thousand views", "4h ago");

            footer.bind(video);
            assertEquals("Artist", channel.getText().toString());
            assertEquals("21 thousand views • 4h ago", meta.getContentDescription().toString());

            video.itemType = MediaItem.TYPE_PLAYLIST;
            footer.bind(video);
            assertEquals(View.GONE, channel.getVisibility());
        }
    }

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
            RecyclerView grid = activity.findViewById(R.id.mobile_content_grid);
            activity.attachFeed(grid);
            View frame = activity.findViewById(R.id.mobile_top_bar_frame);
            View bar = activity.findViewById(R.id.mobile_top_bar);
            View scrim = activity.findViewById(R.id.mobile_status_scrim);
            View spinner = swipe.getChildAt(swipe.getChildAt(0) == grid ? 1 : 0);
            ((android.view.ViewGroup.MarginLayoutParams) frame.getLayoutParams()).topMargin = 24;
            scrim.getLayoutParams().height = 24;
            BrowseRefreshIndicator indicator = new BrowseRefreshIndicator(swipe, grid, frame, bar, scrim);

            View root = activity.findViewById(R.id.mobile_browse_root);
            layoutFeed(root);
            int expanded = frame.getBottom();
            assertTrue(expanded > scrim.getBottom());
            assertFalse(swipe.isRefreshing());
            assertEquals(View.GONE, spinner.getVisibility());

            BrowsePresenter presenter = ReflectionHelpers.callConstructor(BrowsePresenter.class,
                    ReflectionHelpers.ClassParameter.from(android.content.Context.class, activity));
            presenter.setView(activity);
            indicator.bindRefresh(done -> {
                activity.mPull = new MobileBrowseActivity.FeedPull(done);
                MobileBrowseActivity.FeedPull pull = activity.mPull;
                presenter.refresh(false, () -> pull.onLoadFinished(pull::finish));
            });

            swipe.onNestedScrollAccepted(grid, grid, ViewCompat.SCROLL_AXIS_VERTICAL);
            swipe.onNestedScroll(grid, 0, 0, 0, -16);
            float firstTop = visibleSpinnerTop(spinner);
            swipe.onNestedScroll(grid, 0, 0, 0, -16);
            float secondTop = visibleSpinnerTop(spinner);
            assertTrue(secondTop > firstTop + 4);
            assertTrue(firstTop >= expanded);
            swipe.onNestedPreScroll(grid, 0, 12, new int[2]);
            assertTrue(visibleSpinnerTop(spinner) < secondTop);
            assertTrue(visibleSpinnerTop(spinner) >= expanded);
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
            assertEquals(View.GONE, spinner.getVisibility());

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
            idle(250);
            assertTrue(swipe.isRefreshing());
            assertEquals(View.VISIBLE, spinner.getVisibility());
            assertFalse(activity.mPull.hasReplacement()); // the clear-before-load is not a result
            assertEquals("old-card", activity.mAdapter.getCurrentList().get(0).videoId);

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
            // Home removes this row before the activity sees it.
            MediaGroup filtered = (MediaGroup) Proxy.newProxyInstance(MediaGroup.class.getClassLoader(),
                    new Class<?>[] {MediaGroup.class}, (proxy, method, args) -> switch (method.getName()) {
                        case "getTitle" -> "News";
                        case "equals" -> proxy == args[0];
                        case "hashCode" -> System.identityHashCode(proxy);
                        default -> method.invoke(result, args);
                    });
            request.onNext(new ArrayList<>(List.of(filtered)));
            assertTrue(request.hasObservers());
            idle(1);
            assertTrue(swipe.isRefreshing());
            assertEquals("old-card", activity.mAdapter.getCurrentList().get(0).videoId);

            request.onNext(new ArrayList<>(List.of(result)));
            assertEquals(1, activity.mLoadedCards);
            assertTrue(request.hasObservers()); // Home can stay subscribed after its first page.
            idle(1);
            assertTrue(swipe.isRefreshing()); // the network delivered, but the list has not drawn
            assertEquals("old-card", activity.mAdapter.getCurrentList().get(0).videoId);
            activity.mDiffWork.removeFirst().run(); // commit the replacement
            assertEquals("home-card", activity.mAdapter.getCurrentList().get(0).videoId);
            assertTrue(swipe.isRefreshing());
            layoutFeed(root);
            grid.getViewTreeObserver().dispatchOnPreDraw();
            idle(1);
            assertFalse(swipe.isRefreshing());
            assertEquals(View.GONE, spinner.getVisibility());
            request.onComplete();

            // Hiding the spinner on pause leaves the outstanding replacement alive.
            PublishSubject<List<MediaGroup>> pausedRequest = PublishSubject.create();
            rowSources.put(sectionId, pausedRequest);
            swipe.onNestedScrollAccepted(grid, grid, ViewCompat.SCROLL_AXIS_VERTICAL);
            swipe.onNestedScroll(grid, 0, 0, 0, -90);
            swipe.onStopNestedScroll(grid);
            finishSpinnerAnimation(spinner);
            ReflectionHelpers.callInstanceMethod(spinner, "onAnimationEnd");
            indicator.clear();
            assertEquals(View.GONE, spinner.getVisibility());
            pausedRequest.onNext(new ArrayList<>(List.of(result)));
            assertEquals(2, activity.mLoadedCards);
            activity.mDiffWork.removeFirst().run();
            layoutFeed(root);
            grid.getViewTreeObserver().dispatchOnPreDraw();
            pausedRequest.onComplete();
            assertEquals(1, activity.mAdapter.getItemCount());

            // A fresh Home response can also arrive inside AndroidX's OnRefreshListener.
            rowSources.put(sectionId, Observable.just(new ArrayList<>(List.of(result))));
            swipe.onNestedScrollAccepted(grid, grid, ViewCompat.SCROLL_AXIS_VERTICAL);
            swipe.onNestedScroll(grid, 0, 0, 0, -90);
            swipe.onStopNestedScroll(grid);
            finishSpinnerAnimation(spinner);
            ReflectionHelpers.callInstanceMethod(spinner, "onAnimationEnd");
            assertEquals(3, activity.mLoadedCards);
            assertTrue(swipe.isRefreshing());
            idle(1);
            assertTrue(swipe.isRefreshing());
            activity.mDiffWork.removeFirst().run();
            layoutFeed(root);
            grid.getViewTreeObserver().dispatchOnPreDraw();
            idle(1);
            assertFalse(swipe.isRefreshing());
            assertEquals(View.GONE, spinner.getVisibility());
        }
    }

    private static void layoutFeed(View root) {
        root.measure(View.MeasureSpec.makeMeasureSpec(411, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(900, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, 411, 900);
    }

    public static class RefreshActivity extends Activity implements BrowseView {
        final ArrayDeque<Runnable> mDiffWork = new ArrayDeque<>();
        int mLoadedCards;
        MobileBrowseActivity.FeedPull mPull;
        ListAdapter<Video, RecyclerView.ViewHolder> mAdapter;
        RecyclerView mGrid;

        void attachFeed(RecyclerView grid) {
            mGrid = grid;
            mGrid.setLayoutManager(new LinearLayoutManager(this));
            var diff = new DiffUtil.ItemCallback<Video>() {
                @Override public boolean areItemsTheSame(Video a, Video b) { return a.videoId.equals(b.videoId); }
                @Override public boolean areContentsTheSame(Video a, Video b) { return a == b; }
            };
            mAdapter = new ListAdapter<>(new AsyncDifferConfig.Builder<>(diff)
                    .setBackgroundThreadExecutor(mDiffWork::add).setMainThreadExecutor(Runnable::run).build()) {
                @Override public RecyclerView.ViewHolder onCreateViewHolder(ViewGroup parent, int type) {
                    return new RecyclerView.ViewHolder(new TextView(parent.getContext())) {};
                }
                @Override public void onBindViewHolder(RecyclerView.ViewHolder holder, int position) {
                    ((TextView) holder.itemView).setText(getItem(position).title);
                }
            };
            mGrid.setAdapter(mAdapter);
            Video old = new Video();
            old.videoId = "old-card";
            old.title = "Displayed card";
            mAdapter.submitList(List.of(old));
        }

        @Override public void addSection(int index, BrowseSection section) {}
        @Override public void removeSection(BrowseSection section) {}
        @Override public void removeAllSections() {}
        @Override public void selectSection(int index, boolean focusOnContent) {}
        @Override public void updateSection(VideoGroup group) {
            MobileBrowseActivity.FeedPull pull = mPull;
            if (pull.acceptReplacement(group.getVideos())) {
                mLoadedCards += group.getVideos().size();
                mAdapter.submitList(List.copyOf(group.getVideos()),
                        () -> MobileBrowseActivity.afterGridLayout(mGrid, pull::finish));
            }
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

    private static float visibleSpinnerTop(View spinner) {
        return spinner.getY() + spinner.getHeight() * (1 - spinner.getScaleY()) / 2;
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
            assertBrowseActionOrder(activity);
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
                    R.layout.activity_mobile_channel_uploads}) {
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
            ViewGroup content = activity.findViewById(android.R.id.content);
            View player = activity.getLayoutInflater().inflate(R.layout.activity_mobile_playback, content, false);
            content.addView(player);
            PodcastToggle playerToggle = player.findViewById(R.id.mobile_player_podcast);
            View cast = player.findViewById(R.id.mobile_player_cast);
            ViewGroup options = (ViewGroup) cast.getParent();
            assertEquals(options, playerToggle.getParent());
            assertEquals(options.indexOfChild(cast) - 1, options.indexOfChild(playerToggle));
            assertEquals(cast.getLayoutParams().width, playerToggle.getLayoutParams().width);
            assertEquals(cast.getLayoutParams().height, playerToggle.getLayoutParams().height);
            assertTrue(playerToggle.isSelected());
            assertEquals(activity.getColor(R.color.mobile_player_cast_active),
                    playerToggle.getImageTintList().getDefaultColor());

            playerToggle.performClick();
            assertFalse(playerToggle.isSelected());
            assertFalse(toggle.isSelected());
            assertNull(playerToggle.getImageTintList());
            assertEquals(activity.getText(R.string.mobile_podcast_off), ViewCompat.getStateDescription(playerToggle));

            toggle.performClick();
            assertTrue(toggle.isSelected());
            assertTrue(playerToggle.isSelected());
            assertEquals(activity.getText(R.string.mobile_podcast_on), ViewCompat.getStateDescription(playerToggle));
            playerToggle.performClick();
            assertFalse(PodcastMode.isEnabled(activity));
            assertFalse(toggle.isSelected());
            assertNull(hintOf(activity));
        }
    }

    private static void assertBrowseActionOrder(Activity activity) {
        View root = activity.findViewById(android.R.id.content);
        View title = activity.findViewById(R.id.mobile_title_bar);
        View account = activity.findViewById(R.id.mobile_you_button);
        View[] actions = {
                activity.findViewById(R.id.mobile_switch_audio),
                activity.findViewById(R.id.mobile_podcast_toggle),
                activity.findViewById(R.id.mobile_cast_button),
                activity.findViewById(R.id.mobile_search_button),
                activity.findViewById(R.id.mobile_feedback_button),
                (View) account.getParent()
        };
        int actionWidth = activity.getResources().getDimensionPixelSize(R.dimen.mobile_icon_action_width);
        int originalVisibility = actions[0].getVisibility();
        for (boolean switchShown : new boolean[] {true, false}) {
            actions[0].setVisibility(switchShown ? View.VISIBLE : View.GONE);
            layoutFeed(root);
            int first = switchShown ? 0 : 1;
            assertEquals(411 - 8 - actionWidth * (actions.length - first), title.getRight());
            assertEquals(title.getRight(), actions[first].getLeft());
            for (int i = first; i < actions.length; i++) {
                assertEquals(View.VISIBLE, actions[i].getVisibility());
                if (i + 1 < actions.length) {
                    assertEquals(actions[i].getRight(), actions[i + 1].getLeft());
                    assertEquals(i + 1 == actions.length - 1 ? account.getId() : actions[i + 1].getId(),
                            actions[i].getAccessibilityTraversalBefore());
                }
            }
            assertEquals(411 - 8, actions[actions.length - 1].getRight());
        }
        actions[0].setVisibility(originalVisibility);
    }

    private static TextView hintOf(Activity activity) {
        return activity.findViewById(com.google.android.material.R.id.snackbar_text);
    }

    private static void idle(long millis) {
        org.robolectric.Shadows.shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(millis));
    }

}
