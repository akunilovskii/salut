package com.liskovsoft.smartyoutubetv2.common.app.views;

import com.liskovsoft.mediaserviceinterfaces.data.LiveBroadcast;
import com.liskovsoft.mediaserviceinterfaces.data.MediaItemMetadata;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.manager.PlayerManager;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.listener.PlayerEventListener;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.VideoGroup;

public interface PlaybackView extends PlayerManager {
    void showProgressBar(boolean show);

    /** The first video shown below the current video on mobile. */
    default Video getVisibleNextVideo() { return null; }

    default boolean isVisibleNextQueueLocked() { return false; }

    /** Keep that visible order while advancing through it. */
    default void lockVisibleNextQueue() {}

    /** A direct open or in-player selection supersedes a pending shortcut. Autoplay uses onNewVideo. */
    default void onExplicitVideoSelection() {}

    /** Mobile source playlists retain their full displayed list independently of /next metadata. */
    default void saveSourceProgress(Video video, long positionMs, long durationMs) {}
    default boolean hasSourcePlaylist() { return false; }
    default int getSourcePlaylistPlaybackMode(int storedMode) { return storedMode; }
    default boolean isSourcePlaylistLoading() { return false; }
    default void onSuggestionGroupLoadFinished(VideoGroup group) {}

    /**
     * NEWTUBE(mobile-ttff): deliver the single {@link MediaItemMetadata} that
     * {@code SuggestionsController} already loads to the View, so the touch watch-header can bind from
     * it instead of firing a duplicate {@code getMetadataObserve}. No-op default -> TV
     * (PlaybackFragment / PlaybackActivity / EmbedPlayerView) behavior is unchanged; only
     * {@code MobilePlaybackActivity} overrides it.
     */
    default void onWatchMetadata(MediaItemMetadata metadata) {}
    default boolean supportsWatchTranscript() { return false; }

    default void onWatchSubtitles(String videoId,
            java.util.List<com.liskovsoft.mediaserviceinterfaces.data.MediaSubtitle> subtitles) {}

    default void onWatchBroadcast(String videoId, LiveBroadcast broadcast) {}

    /**
     * NEWTUBE(offline-ux): a PERSISTENT status line over the video box, or {@code null} to clear it.
     * The dead state after a lost connection has no other honest surface: {@code setTitle} is
     * overwritten by the metadata bind of every recovery reload, and a toast is gone in a few
     * seconds while the outage lasts minutes. Set when playback stops for good, cleared only when
     * it genuinely resumes or the user moves on - it deliberately stays up across retries.
     */
    default void showPlaybackNotice(String message) {}
    default void onPlaybackRecoveryExhausted() {}
    default boolean wantsPlaybackRecovery() { return true; }
}
