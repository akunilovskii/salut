package com.newtube.mobile.ui.channel;

import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup;
import com.liskovsoft.mediaserviceinterfaces.data.MediaItem;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.VideoGroup;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** A server shelf is a source of cards, never a tab title. */
final class ChannelTabs {
    static final int VIDEOS = 0;
    static final int STREAMS = 1;
    static final int SHORTS = 4;
    static final int PLAYLISTS = 3;

    void addStream(Video card) {
        Video prior = streams.get(card.videoId);
        if (prior == null || card.isLive || card.isUpcoming || (!prior.isLive && !prior.isUpcoming)) {
            streams.put(card.videoId, card);
        }
    }

    static void orderStreams(List<Video> cards) {
        cards.sort(java.util.Comparator.comparingInt(v -> v.isLive || v.isUpcoming ? 0 : 1));
    }

    static final class Row {
        final String title;
        final List<Video> cards = new java.util.ArrayList<>();
        VideoGroup group;
        String playlist;
        boolean streams, upcoming;

        Row(String title, MediaGroup media) {
            this.title = title;
            String params = media != null ? media.getParams() : null;
            String key = ChannelTabShortcuts.destinationKey(title, params);
            if (key.startsWith("params:")) key = ChannelTabShortcuts.destinationKey(title, null);
            upcoming = "upcoming".equals(key);
            streams = upcoming || "live".equals(key) || "past-live".equals(key)
                    || (media != null && media.getType() == MediaGroup.TYPE_LIVE);
            if (media != null) {
                playlist = media.getShelfPlaylistId();
                if (playlist == null && media.getType() == MediaGroup.TYPE_CHANNEL) {
                    playlist = browsePlaylist(media.getChannelId());
                }
            }
        }
    }

    private final Map<String, Video> videos = new LinkedHashMap<>();
    private final Map<String, Video> streams = new LinkedHashMap<>();
    private final Map<String, Video> playlists = new LinkedHashMap<>();
    private final Map<Integer, VideoGroup> pages = new LinkedHashMap<>();

    static int claimLinkedTab(Video link, String channelId, Set<String> requested) {
        if (!ChannelTabShortcuts.isShortcut(link) || link.isPlaylistCard() || channelId == null
                || (!channelId.equals(link.channelId) && !channelId.startsWith("@"))) return -1;
        String destination = ChannelTabShortcuts.destinationKey(link.title, link.playlistParams);
        int tab;
        switch (destination) {
            case "videos": tab = VIDEOS; break;
            case "live":
            case "upcoming":
            case "past-live": tab = STREAMS; break;
            case "playlists": tab = PLAYLISTS; break;
            default: return -1;
        }
        // Live and archived broadcasts share a tab but have separate requests.
        return requested.add(destination) ? tab : -1;
    }

    private static String browsePlaylist(String id) {
        return id != null && id.startsWith("VL") && id.length() > 2 ? id.substring(2) : null;
    }

    private static Video playlistCard(String id, String title, Video cover) {
        Video card = new Video();
        card.itemType = MediaItem.TYPE_PLAYLIST;
        card.playlistId = id;
        card.title = title;
        card.cardImageUrl = cover.cardImageUrl;
        card.bgImageUrl = cover.bgImageUrl;
        return card;
    }

    private void page(int tab, VideoGroup group) {
        if (group != null && group.getNextPageKey() != null && !group.isEmpty()) {
            pages.putIfAbsent(tab, group);
        }
    }

    void add(Row row) {
        String playlist = row.playlist;
        if (playlist == null && row.cards.size() > 1) {
            // Some responses put a user playlist ID on every preview instead of the shelf.
            String candidate = row.cards.get(0).playlistId;
            if (candidate != null && candidate.startsWith("PL")) {
                playlist = candidate;
                for (Video item : row.cards) {
                    if (!candidate.equals(item.playlistId) || item.videoId == null || item.isPlaylistCard()) {
                        playlist = null;
                        break;
                    }
                }
            }
        }
        if (playlist != null && !row.cards.isEmpty() && row.title != null && !row.title.isEmpty()) {
            // The shelf previews the playlist. Open its complete native list by ID on tap.
            playlists.putIfAbsent(playlist, playlistCard(playlist, row.title, row.cards.get(0)));
            return;
        }
        if (row.cards.isEmpty()) page(row.streams ? STREAMS : VIDEOS, row.group);
        for (Video card : row.cards) {
            if (card.isPlaylistCard() || (card.playlistId != null
                    && (card.videoId == null || card.isBadgePlaylistInChannel()))) {
                String id = card.playlistId != null ? card.playlistId : browsePlaylist(card.channelId);
                if (id != null) {
                    // Keep actual playlist cards in preference to previews.
                    playlists.put(id, card.videoId == null && card.channelId == null ? card
                            : playlistCard(id, card.getTitle(), card));
                } else if (card.channelId != null) {
                    playlists.putIfAbsent(card.channelId, card);
                }
                page(PLAYLISTS, row.group);
            } else if (card.videoId != null) {
                if (row.streams || card.isLive || card.isLiveEnd || card.isUpcoming) {
                    if (row.upcoming && !card.isLive && !card.isLiveEnd) card.isUpcoming = true;
                    addStream(card);
                    videos.remove(card.videoId);
                    page(STREAMS, row.group);
                } else {
                    // A duplicate replay can be the only item on a page of ordinary uploads.
                    // Its source must still be pageable in either delivery order.
                    page(VIDEOS, row.group);
                    if (!streams.containsKey(card.videoId)) videos.putIfAbsent(card.videoId, card);
                }
            }
        }
    }

    Map<String, Video> items(int tab) {
        if (tab == VIDEOS) return videos;
        if (tab == STREAMS) return streams;
        if (tab == PLAYLISTS) return playlists;
        throw new IllegalArgumentException("Unknown channel tab");
    }

    VideoGroup continuation(int tab) {
        return pages.get(tab);
    }
}
