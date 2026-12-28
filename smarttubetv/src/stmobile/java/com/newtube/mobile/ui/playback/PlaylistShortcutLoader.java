package com.newtube.mobile.ui.playback;

import com.liskovsoft.mediaserviceinterfaces.ContentService;
import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.VideoGroup;
import com.liskovsoft.youtubeapi.common.models.impl.mediaitem.BaseMediaItem;
import com.newtube.mobile.ui.common.ShortsFilter;

import java.util.HashSet;
import java.util.Set;
import java.util.function.BooleanSupplier;

/** Scan only through the saved item. The existing source queue owns subsequent continuation. */
final class PlaylistShortcutLoader {
    final Video card = new Video();
    VideoGroup group;
    Video selected;

    PlaylistShortcutLoader(String list, String title) {
        card.playlistId = list;
        card.title = title;
    }

    PlaylistShortcutLoader load(ContentService service, String saved, long position, BooleanSupplier valid) {
        if (!valid.getAsBoolean()) return this;
        MediaGroup page = service.getGroup(new BaseMediaItem() {
            @Override public String getPlaylistId() { return card.playlistId; }
            @Override public String getTitle() { return card.title; }
        });
        Set<String> seen = new HashSet<>();
        Video first = null;
        while (page != null && valid.getAsBoolean()) {
            int start = group == null ? 0 : group.getVideos().size();
            group = group == null ? VideoGroup.from(page) : VideoGroup.from(group, page);
            java.util.List<Video> videos = group.getVideos();
            for (int i = start; i < videos.size(); i++) {
                Video video = videos.get(i);
                if (!video.hasVideo() || video.videoId.isEmpty() || video.isUpcoming || ShortsFilter.isShort(video)) continue;
                if (video.playlistId == null) video.playlistId = card.playlistId;
                if (first == null) first = video;
                if (selected == null && (saved == null || video.videoId.equals(saved))) {
                    selected = video;
                }
            }
            if (selected != null || page.getNextPageKey() == null || page.getNextPageKey().isEmpty()) {
                if (selected == null) selected = first;
                break;
            }
            if (!valid.getAsBoolean()) return this;
            if (!seen.add(page.getNextPageKey())) throw new IllegalStateException("Repeated playlist continuation");
            page = service.continueGroup(page);
            if (page == null) throw new IllegalStateException("Missing playlist continuation");
        }
        if (selected != null && !selected.isLive) {
            // Positive pending timestamps supersede shared video history, including a fresh start.
            selected.pendingPosMs = selected.videoId.equals(saved) ? Math.max(1, position) : 1;
        }
        return this;
    }
}
