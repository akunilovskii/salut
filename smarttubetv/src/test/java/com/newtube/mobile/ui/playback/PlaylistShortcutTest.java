package com.newtube.mobile.ui.playback;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.app.Application;
import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.Intent;
import android.content.SharedPreferences;

import com.liskovsoft.mediaserviceinterfaces.ContentService;
import com.liskovsoft.mediaserviceinterfaces.SignInService;
import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup;
import com.liskovsoft.mediaserviceinterfaces.data.MediaItem;
import com.liskovsoft.mediaserviceinterfaces.oauth.Account;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.PlaybackPresenter;
import com.liskovsoft.smartyoutubetv2.common.misc.MediaServiceManager;
import com.liskovsoft.smartyoutubetv2.tv.R;
import com.liskovsoft.youtubeapi.common.models.impl.mediaitem.BaseMediaItem;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.annotation.ConscryptMode;
import org.robolectric.shadows.ShadowChoreographer;
import org.robolectric.util.ReflectionHelpers;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Function;

import io.reactivex.rxjava3.android.plugins.RxAndroidPlugins;
import io.reactivex.rxjava3.plugins.RxJavaPlugins;
import io.reactivex.rxjava3.schedulers.TestScheduler;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, manifest = Config.NONE, application = Application.class)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class PlaylistShortcutTest {
    private final Application app = RuntimeEnvironment.getApplication();
    private final SharedPreferences prefs = PlaylistShortcut.store(app);

    @Test public void registrationAndPositionBelongToBothAccountAndList() {
        PlaylistShortcut a = new PlaylistShortcut("a", "WL");
        PlaylistShortcut b = new PlaylistShortcut("b", "WL");
        PlaylistShortcut c = new PlaylistShortcut("a", "PL");
        a.save(prefs, "shared", 21000, 60000);
        c.save(prefs, "shared", 7000, 60000);
        String id = a.register(prefs, "List");
        assertEquals(id, a.register(prefs, "Renamed"));
        assertNotEquals(id, b.register(prefs, "List"));
        assertNull(PlaylistShortcut.lookup(prefs, id, "b"));
        assertNull(PlaylistShortcut.lookup(prefs, "WL", "a"));
        assertNull(b.video(prefs));
        PlaylistShortcut restored = PlaylistShortcut.lookup(prefs, id, "a");
        assertEquals("shared", restored.video(prefs));
        assertEquals(21000, restored.position(prefs));
        assertEquals(7000, c.position(prefs));
        a.save(prefs, "shared", 59999, 60000);
        assertEquals(0, restored.position(prefs));
    }

    @Test public void reorderedLaterPageKeepsSourceAndPositionAndStopsAtMatch() {
        PlaylistShortcutLoader result = new PlaylistShortcutLoader("WL", "Later").load(
                pages(page("next", "first"), page("more", "before", "saved", "after")), "saved", 42000, () -> true);
        assertEquals("saved", result.selected.videoId);
        assertEquals(42000, result.selected.pendingPosMs);
        assertEquals("WL", result.selected.playlistId);
        VisibleNextQueue queue = new VisibleNextQueue();
        assertTrue(queue.startPlaylist(result.group.getVideos(), result.selected));
        assertEquals(2, queue.currentSourceIndex());
        assertEquals("after", queue.remaining().get(0).videoId);
        assertEquals("more", queue.sourceGroup().getNextPageKey());
    }

    @Test public void removedOrNewStartsFreshAndEmptyDoesNotDispatch() {
        for (String saved : new String[]{null, "removed"}) {
            PlaylistShortcutLoader result = new PlaylistShortcutLoader("PL", "List")
                    .load(pages(page(null, "first", "second")), saved, 42000, () -> true);
            assertEquals("first", result.selected.videoId);
            assertEquals(1, result.selected.pendingPosMs);
        }
        assertNull(new PlaylistShortcutLoader("PL", "List").load(pages(page(null)), null, 0, () -> true).selected);
        assertNull(new PlaylistShortcutLoader("PL", "List").load(pages(), null, 0, () -> false).selected);
    }

    private void withAccount(Runnable test) {
        MediaServiceManager manager = MediaServiceManager.instance();
        SignInService original = ReflectionHelpers.getField(manager, "mSignInService");
        Account owner = proxy(Account.class, method -> {
            switch (method) {
                case "getId": return 2;
                case "getName": return "test";
                case "isEmpty": return false;
                default: return null;
            }
        });
        ReflectionHelpers.setField(manager, "mSignInService", proxy(SignInService.class,
                method -> "getSelectedAccount".equals(method) ? owner : null));
        TestScheduler network = new TestScheduler();
        RxJavaPlugins.setIoSchedulerHandler(ignored -> network);
        try {
            test.run();
        } finally {
            ReflectionHelpers.setField(manager, "mSignInService", original);
            RxJavaPlugins.setIoSchedulerHandler(null);
            RxAndroidPlugins.setMainThreadSchedulerHandler(null);
        }
    }

    @Test @Config(shadows = OfflinePlaylists.class)
    public void privateEntryAndLauncherAndNotificationReturnToTheSameActivity() {
        withAccount(() -> {
            PlaylistShortcut later = new PlaylistShortcut(PlaylistShortcut.currentAccount(), "WL");
            later.save(prefs, "WL-saved", 15000, 90000);
            String id = later.register(prefs, "Later");
            Intent shortcut = PlaylistShortcut.intent(app, id);
            assertEquals(1, shortcut.getExtras().size());
            Activity entry = Robolectric.buildActivity(PlaylistShortcutActivity.class, shortcut).create().get();
            assertTrue(entry.isFinishing());
            Intent launch = shadowOf(entry).getNextStartedActivity();
            assertEquals(new ComponentName(app, MobilePlaybackActivity.class), launch.getComponent());
            assertEquals(id, launch.getStringExtra("id"));
            var controller = Robolectric.buildActivity(MobilePlaybackActivity.class, launch);
            MobilePlaybackActivity player = controller.get();
            player.setTheme(R.style.Theme_NewTube_Player);
            shadowOf(app).declareComponentUnbindable(new ComponentName(app, MobilePlaybackService.class));
            ShadowChoreographer.setPaused(true);
            var service = Robolectric.buildService(MobilePlaybackService.class).create();
            controller.create().start();
            ReflectionHelpers.setField(player, "mPlaybackService", service.get());
            TestScheduler scan = new TestScheduler();
            TestScheduler delivery = new TestScheduler();
            RxJavaPlugins.setIoSchedulerHandler(ignored -> scan);
            RxAndroidPlugins.setMainThreadSchedulerHandler(ignored -> delivery);
            controller.resume();
            assertFalse(player.isFinishing());
            assertEquals(0f, player.getWindow().getAttributes().alpha, 0f);
            assertTrue(player.hasShortcutSession());
            assertTrue(service.get().hasActivePlaybackNotification());
            assertTrue((boolean) ReflectionHelpers.getField(player, "mBackgroundAudioMode"));
            Object engine = ReflectionHelpers.getField(player, "mPlayer");
            scan.triggerActions();
            RxJavaPlugins.setIoSchedulerHandler(ignored -> new TestScheduler());
            RxAndroidPlugins.setMainThreadSchedulerHandler(null);
            delivery.triggerActions();
            assertEquals("WL-saved", player.getVideo().videoId);
            player.saveSourceProgress(player.getVideo(), 16000, 90000);
            assertEquals(16000, PlaylistShortcut.lookup(prefs, id, PlaylistShortcut.currentAccount()).position(prefs));
            Activity launcher = Robolectric.buildActivity(Activity.class).create().get();
            assertTrue(SystemPipBridge.restoreFromLauncher(launcher));
            Intent back = shadowOf(launcher).getNextStartedActivity();
            PendingIntent notification = ReflectionHelpers.callInstanceMethod(player, "buildContentIntent");
            assertTrue(back.filterEquals(shadowOf(notification).getSavedIntent()));
            assertTrue((back.getFlags() & Intent.FLAG_ACTIVITY_REORDER_TO_FRONT) != 0);
            controller.pause().stop().restart().start().newIntent(back).resume();
            assertFalse((boolean) ReflectionHelpers.getField(player, "mBackgroundAudioMode"));
            assertSame(engine, ReflectionHelpers.getField(player, "mPlayer"));
            assertFalse(player.hasShortcutSession());
            assertTrue(player.hasSourcePlaylist());
            assertEquals("WL-saved", player.getVideo().videoId);
            assertEquals(1f, player.getWindow().getAttributes().alpha, 0f);
            controller.pause().stop().destroy();
            service.destroy();
        });
    }

    @Implements(className = "com.liskovsoft.youtubeapi.service.YouTubeContentService", isInAndroidSdk = false)
    public static class OfflinePlaylists {
        static int calls;
        @Implementation protected MediaGroup getGroup(MediaItem card) {
            calls++;
            return page(null, card.getPlaylistId() + "-first", card.getPlaylistId() + "-saved");
        }
    }

    private void withPlayingPlaylist(BiConsumer<ActivityController<MobilePlaybackActivity>, Video> test) {
        withAccount(() -> {
            OfflinePlaylists.calls = 0;
            var controller = Robolectric.buildActivity(MobilePlaybackActivity.class);
            MobilePlaybackActivity player = controller.get();
            player.setTheme(R.style.Theme_NewTube_Player);
            shadowOf(app).declareComponentUnbindable(new ComponentName(app, MobilePlaybackService.class));
            ShadowChoreographer.setPaused(true);
            var service = Robolectric.buildService(MobilePlaybackService.class).create();
            controller.create(new android.os.Bundle()).start().resume();
            ReflectionHelpers.setField(player, "mPlaybackService", service.get());
            PlaylistShortcutLoader old = new PlaylistShortcutLoader("A", "Old")
                    .load(pages(page(null, "a1", "a2")), null, 0, () -> true);
            SourcePlaybackLaunch.preparePlaylist(old.selected, old.group.getVideos(), old.card, "Old", false);
            player.setVideo(old.selected);
            try {
                test.accept(controller, old.group.getVideos().get(1));
            } finally {
                controller.pause().stop().destroy();
                service.destroy();
            }
        });
    }

    @Test @Config(shadows = OfflinePlaylists.class)
    public void previousPlaylistAdvancesWhileRepeatedShortcutWaitsForDelivery() {
        withPlayingPlaylist((controller, following) -> {
            MobilePlaybackActivity player = controller.get();
            PlaylistShortcut next = new PlaylistShortcut(PlaylistShortcut.currentAccount(), "B");
            next.save(prefs, "B-saved", 42000, 90000);
            String id = next.register(prefs, "Next");
            Intent launch = MobilePlaybackActivity.returnIntent(app).setAction(PlaylistShortcut.ACTION).putExtra("id", id);
            TestScheduler scan = new TestScheduler();
            TestScheduler delivery = new TestScheduler();
            RxJavaPlugins.setIoSchedulerHandler(ignored -> scan);
            RxAndroidPlugins.setMainThreadSchedulerHandler(ignored -> delivery);
            controller.pause().newIntent(launch).resume();
            scan.triggerActions();
            assertEquals(1, OfflinePlaylists.calls);
            player.lockVisibleNextQueue();
            player.setVideo(following);
            assertTrue(player.hasSourcePlaylist());
            assertEquals("a2", player.getVideo().videoId);
            assertTrue(player.hasShortcutSession());
            controller.pause().newIntent(launch).resume();
            scan.triggerActions();
            assertEquals(1, OfflinePlaylists.calls);
            RxJavaPlugins.setIoSchedulerHandler(ignored -> new TestScheduler());
            RxAndroidPlugins.setMainThreadSchedulerHandler(null);
            delivery.triggerActions();
            assertEquals("B-saved", player.getVideo().videoId);
            assertEquals(42000, player.getVideo().pendingPosMs);
            assertTrue(player.hasSourcePlaylist());
        });
    }

    @Test @Config(shadows = OfflinePlaylists.class)
    public void queuedResultsCannotOverrideANewerShortcutOrExplicitSelection() {
        withPlayingPlaylist((controller, following) -> {
            MobilePlaybackActivity player = controller.get();
            TestScheduler scan = new TestScheduler();
            TestScheduler first = new TestScheduler();
            TestScheduler second = new TestScheduler();
            RxJavaPlugins.setIoSchedulerHandler(ignored -> scan);
            for (String list : new String[]{"B", "C"}) {
                String id = new PlaylistShortcut(PlaylistShortcut.currentAccount(), list).register(prefs, list);
                Intent launch = MobilePlaybackActivity.returnIntent(app)
                        .setAction(PlaylistShortcut.ACTION).putExtra("id", id);
                RxAndroidPlugins.setMainThreadSchedulerHandler(ignored -> list.equals("B") ? first : second);
                controller.pause().newIntent(launch).resume();
                scan.triggerActions();
            }
            assertEquals(2, OfflinePlaylists.calls);
            RxJavaPlugins.setIoSchedulerHandler(ignored -> new TestScheduler());
            RxAndroidPlugins.setMainThreadSchedulerHandler(null);
            first.triggerActions();
            assertEquals("a1", player.getVideo().videoId);
            assertTrue(player.hasShortcutSession());
            PlaybackPresenter.instance(player).onSuggestionItemClicked(following);
            second.triggerActions();
            assertEquals("a2", player.getVideo().videoId);
            assertFalse(player.hasShortcutSession());
        });
    }

    @Test public void unknownHandlesCannotSupplyPlaylistOrVideoExtras() {
        Intent request = PlaylistShortcut.intent(app, "unknown").putExtra("playlist", "WL").putExtra("videoId", "x");
        Activity entry = Robolectric.buildActivity(PlaylistShortcutActivity.class, request).create().get();
        assertNull(shadowOf(entry).getNextStartedActivity());
        assertTrue(entry.isFinishing());
    }

    @Test public void lostAccountDuringResolutionPreventsContinuation() {
        java.util.concurrent.atomic.AtomicInteger checks = new java.util.concurrent.atomic.AtomicInteger();
        PlaylistShortcutLoader result = new PlaylistShortcutLoader("WL", "Later")
                .load(pages(page("more", "first")), "second", 12000, () -> checks.incrementAndGet() <= 2);
        assertNull(result.selected);
    }

    @Test(expected = IllegalStateException.class)
    public void repeatedContinuationDoesNotLoopOrOverwriteProgress() {
        new PlaylistShortcutLoader("WL", "Later").load(pages(page("same", "first"), page("same", "next")),
                "removed", 42000, () -> true);
    }

    private static <T> T proxy(Class<T> type, Function<String, Object> answer) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type},
                (object, method, args) -> answer.apply(method.getName())));
    }

    private static ContentService pages(MediaGroup... pages) {
        var remaining = new ArrayList<>(java.util.Arrays.asList(pages));
        return proxy(ContentService.class, method -> remaining.remove(0));
    }

    private static MediaGroup page(String next, String... ids) {
        List<MediaItem> items = new ArrayList<>();
        for (String id : ids) items.add(new BaseMediaItem() {
            @Override public String getVideoId() { return id; }
        });
        return proxy(MediaGroup.class, method -> {
            switch (method) {
                case "getMediaItems": return items;
                case "getNextPageKey": return next;
                case "getType": return MediaGroup.TYPE_CHANNEL_UPLOADS;
                default: return null;
            }
        });
    }
}
