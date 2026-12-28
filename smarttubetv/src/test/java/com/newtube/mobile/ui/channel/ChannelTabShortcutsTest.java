package com.newtube.mobile.ui.channel;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.app.Application;

import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;

import com.liskovsoft.smartyoutubetv2.common.app.models.data.VideoGroup;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** NEWTUBE(#63): the channel's untitled shortcut row is labelled "More", not "Videos". */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, manifest = Config.NONE, application = Application.class)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class ChannelTabShortcutsTest {
    private static final String CHANNEL = "UC4-79UOlP48-QNGgCko5p2g";

    @Test
    public void theShortcutRowAsServedForMrBeast2() {
        assertTrue(ChannelTabShortcuts.isShortcutRow(Arrays.asList(
                shortcut("Videos", "8gYHEgVqAIABAg%3D%3D"),
                shortcut("Live", "8gYHEgVKAIABAg%3D%3D"),
                shortcut("Playlists", "8gYLEgliBAoCEGiAAQI%3D"))));
    }

    @Test
    public void otherUntitledSectionsKeepTheVideosFallback() {
        Video video = new Video();
        video.videoId = "_ljhBopSEVI";
        video.playlistParams = "wAEB"; // videos carry params too
        assertFalse("videos", ChannelTabShortcuts.isShortcutRow(Arrays.asList(video)));

        Video channel = new Video();
        channel.title = "MrBeast";
        channel.channelId = "UCX6OQ3DkcsbYNE6H8uQQuVA";
        assertFalse("a shelf of real channels", ChannelTabShortcuts.isShortcutRow(Arrays.asList(channel)));

        Video playlist = shortcut("New Uploads", "kgYPKgtpZklfZndnNTVrOEAB");
        playlist.playlistId = "PLj-VLkYRjRxn9gKg2XKYNP_TtJDTKN2-f";
        assertFalse("playlists", ChannelTabShortcuts.isShortcutRow(Arrays.asList(playlist)));

        assertFalse("mixed", ChannelTabShortcuts.isShortcutRow(
                Arrays.asList(shortcut("Videos", "8gYHEgVqAIABAg%3D%3D"), video)));
        assertFalse("empty", ChannelTabShortcuts.isShortcutRow(new ArrayList<>()));
        assertFalse("null", ChannelTabShortcuts.isShortcutRow(null));
    }

    @Test public void visibleTabsRemoveOnlyRepeatedShortcutsAndKeepUnknownDestinations() {
        java.util.List<Video> shortcuts = Arrays.asList(
                shortcut("Videos", "8gYHEgVqAIABAg%3D%3D"),
                shortcut("Live", "8gYHEgVKAIABAg%3D%3D"),
                shortcut("Courses", "unique-course-params"));
        java.util.List<ChannelTabShortcuts.Destination> visible = Arrays.asList(
                new ChannelTabShortcuts.Destination("Videos", "EgZ2aWRlb3MYAyAAcA"),
                new ChannelTabShortcuts.Destination("Live", "EgZ2aWRlb3MYAyACOAJwA"));
        assertEquals(Arrays.asList(shortcuts.get(2)), ChannelTabShortcuts.withoutVisibleTabs(shortcuts, visible, CHANNEL));
        assertEquals(shortcuts, ChannelTabShortcuts.withoutVisibleTabs(shortcuts, visible, "another-channel"));
    }

    @Test public void liveAndPastStreamsAndSameNamedDistinctDestinationsRemainAvailable() {
        Video live = shortcut("Live", "8gYHEgVKAIABAg%3D%3D");
        Video course = shortcut("Courses", "course-one");
        java.util.List<Video> shortcuts = Arrays.asList(live, course);
        java.util.List<ChannelTabShortcuts.Destination> visible = Arrays.asList(
                new ChannelTabShortcuts.Destination("Past live streams", "EgZ2aWRlb3MYAyACOARwA"),
                new ChannelTabShortcuts.Destination("Courses", "course-two"));
        assertEquals(shortcuts, ChannelTabShortcuts.withoutVisibleTabs(shortcuts, visible, CHANNEL));
    }

    private static Video shortcut(String title, String params) {
        Video video = new Video();
        video.title = title;
        video.channelId = CHANNEL;
        video.playlistParams = params;
        return video;
    }

    private static Video clip(String id) {
        Video video = new Video();
        video.videoId = id;
        return video;
    }

    @Test public void shelvesDoNotBecomeTabsAndLiveReplaysWinOverVideoDuplicates() {
        ChannelTabs tabs = new ChannelTabs();
        ChannelTabs.Row popular = new ChannelTabs.Row("Popular uploads", null);
        Video live = clip("now");
        live.isLive = true;
        popular.cards.addAll(Arrays.asList(clip("a"), clip("b"), live));
        tabs.add(popular);
        ChannelTabs.Row past = new ChannelTabs.Row("Прошедшие трансляции", null);
        past.cards.add(clip("b"));
        tabs.add(past);
        ChannelTabs.Row links = new ChannelTabs.Row(null, null);
        links.cards.add(shortcut("Home", "unknown"));
        tabs.add(links);
        assertEquals(Arrays.asList("a"), new ArrayList<>(tabs.items(ChannelTabs.VIDEOS).keySet()));
        assertEquals(Arrays.asList("now", "b"), new ArrayList<>(tabs.items(ChannelTabs.STREAMS).keySet()));
        ChannelTabs.Row upcoming = new ChannelTabs.Row("Предстоящие трансляции", null);
        upcoming.cards.add(clip("soon"));
        tabs.add(upcoming);
        tabs.addStream(clip("soon")); // WEB duplicate without a time badge
        tabs.addStream(clip("archive"));
        List<Video> ordered = new ArrayList<>(tabs.items(ChannelTabs.STREAMS).values());
        ChannelTabs.orderStreams(ordered);
        assertEquals("now", ordered.get(0).videoId);
        assertEquals("soon", ordered.get(1).videoId);
        assertEquals("b", ordered.get(2).videoId);
        assertEquals("archive", ordered.get(3).videoId);
        assertTrue(tabs.items(ChannelTabs.PLAYLISTS).isEmpty());
    }

    @Test public void playlistsOpenByIdAndNeverByFirstVideoOrTitle() {
        ChannelTabs tabs = new ChannelTabs();
        ChannelTabs.Row shelf = new ChannelTabs.Row("Live", null);
        shelf.playlist = "PLone";
        shelf.cards.add(clip("cover"));
        tabs.add(shelf);
        ChannelTabs.Row entries = new ChannelTabs.Row("Playlists", null);
        Video lockup = new Video();
        lockup.channelId = "VLPLone";
        lockup.title = "Live";
        Video second = new Video();
        second.playlistId = "PLtwo";
        second.title = "Live";
        entries.cards.addAll(Arrays.asList(lockup, second));
        tabs.add(entries);
        assertEquals(2, tabs.items(ChannelTabs.PLAYLISTS).size());
        Video first = tabs.items(ChannelTabs.PLAYLISTS).get("PLone");
        assertFalse(first.hasVideo());
        assertTrue(first.hasPlaylist());
        assertEquals("PLone", first.playlistId);
        assertTrue(tabs.items(ChannelTabs.VIDEOS).isEmpty());
        assertTrue(tabs.items(ChannelTabs.STREAMS).isEmpty());
    }

    @Test public void sharedPlaylistContextMakesOneCardButAnUploadIsStillAVideo() {
        ChannelTabs tabs = new ChannelTabs();
        ChannelTabs.Row shelf = new ChannelTabs.Row("Trip", null);
        Video a = clip("one"), b = clip("two");
        a.playlistId = b.playlistId = "PLtrip";
        shelf.cards.addAll(Arrays.asList(a, b));
        tabs.add(shelf);
        ChannelTabs.Row videos = new ChannelTabs.Row("Videos", null);
        Video upload = clip("three");
        upload.playlistId = "UUuploads";
        videos.cards.add(upload);
        tabs.add(videos);
        assertEquals("Trip", tabs.items(ChannelTabs.PLAYLISTS).get("PLtrip").title);
        assertEquals(1, tabs.items(ChannelTabs.VIDEOS).size());
    }

    @Test public void onlyKnownChannelLinksLoadContent() {
        java.util.Set<String> requested = new java.util.HashSet<>();
        Video live = shortcut("Live", "8gYHEgVKAIABAg%3D%3D");
        Video archive = shortcut("Live", "EgZ2aWRlb3MYAyACOARwA");
        Video scheduled = shortcut("Upcoming", "EgZ2aWRlb3MYAyACOANwA");
        assertEquals(ChannelTabs.STREAMS, ChannelTabs.claimLinkedTab(scheduled, CHANNEL, requested));
        assertEquals(ChannelTabs.STREAMS, ChannelTabs.claimLinkedTab(live, CHANNEL, requested));
        assertEquals(ChannelTabs.STREAMS, ChannelTabs.claimLinkedTab(archive, CHANNEL, requested));
        assertEquals(-1, ChannelTabs.claimLinkedTab(archive, CHANNEL, requested));
        Video link = shortcut("Playlists", "8gYLEgliBAoCEGiAAQI%3D");
        assertEquals(ChannelTabs.PLAYLISTS, ChannelTabs.claimLinkedTab(link, CHANNEL, requested));
        assertEquals(-1, ChannelTabs.claimLinkedTab(link, "other", new java.util.HashSet<>()));
        assertEquals(-1, ChannelTabs.claimLinkedTab(shortcut("Home", "unknown"), CHANNEL, requested));
    }

    @Test public void duplicateReplayDoesNotLoseTheNextPageOfUploads() {
        ChannelTabs.Row uploads = new ChannelTabs.Row("Videos", null);
        uploads.cards.add(clip("replay"));
        uploads.group = new VideoGroup() {
            @Override public String getNextPageKey() { return "page-two"; }
            @Override public boolean isEmpty() { return false; }
        };
        ChannelTabs.Row past = new ChannelTabs.Row("Past live streams", null);
        past.cards.add(clip("replay"));
        for (boolean streamsFirst : new boolean[]{true, false}) {
            ChannelTabs tabs = new ChannelTabs();
            tabs.add(streamsFirst ? past : uploads);
            tabs.add(streamsFirst ? uploads : past);
            assertTrue(tabs.items(ChannelTabs.VIDEOS).isEmpty());
            assertEquals(uploads.group, tabs.continuation(ChannelTabs.VIDEOS));
            assertEquals(1, tabs.items(ChannelTabs.STREAMS).size());
        }
    }
}
