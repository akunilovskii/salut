package com.newtube.mobile.player;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import android.app.Application;
import android.net.Uri;

import androidx.media3.common.C;
import androidx.media3.exoplayer.dash.manifest.DashManifest;
import androidx.media3.exoplayer.dash.manifest.DashManifestParser;
import androidx.media3.exoplayer.hls.playlist.HlsMultivariantPlaylist;
import androidx.media3.exoplayer.hls.playlist.HlsPlaylist;
import androidx.media3.exoplayer.hls.playlist.HlsPlaylistParser;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, manifest = Config.NONE, application = Application.class)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class PodcastManifestsTest {
    private static final Uri BASE = Uri.parse("https://example.com/manifest");
    private static final String VIDEO_DASH = "<AdaptationSet contentType=\"video\" mimeType=\"video/mp4\" codecs=\"avc1.64001e\">"
            + "<Representation id=\"video\" bandwidth=\"100000\"><BaseURL>video.mp4</BaseURL>"
            + "</Representation></AdaptationSet>";
    private static final String AUDIO_DASH = "<AdaptationSet contentType=\"audio\" mimeType=\"audio/mp4\" codecs=\"mp4a.40.2\">"
            + "<Representation id=\"audio\" bandwidth=\"1000\"><BaseURL>audio.mp4</BaseURL>"
            + "</Representation></AdaptationSet>";
    private static final String MUXED_HLS = "#EXT-X-STREAM-INF:BANDWIDTH=200000,"
            + "RESOLUTION=640x360,CODECS=\"avc1.64001e,mp4a.40.2\"\nvideo.m3u8\n";

    @Test
    public void dashDropsVideoBeforePreparingAndPreservesDuration() throws Exception {
        DashManifest original = dash(VIDEO_DASH + AUDIO_DASH);
        DashManifest filtered = PodcastManifests.audioOnly(original);

        assertEquals(2, original.getPeriod(0).adaptationSets.size());
        assertEquals(1, filtered.getPeriod(0).adaptationSets.size());
        assertEquals(C.TRACK_TYPE_AUDIO, filtered.getPeriod(0).adaptationSets.get(0).type);
        assertEquals("audio", filtered.getPeriod(0).adaptationSets.get(0).representations.get(0).format.id);
        assertEquals(original.durationMs, filtered.durationMs);
    }

    @Test
    public void dashRejectsVideoOnly() throws Exception {
        DashManifest original = dash(VIDEO_DASH);
        assertThrows(PodcastManifests.Unavailable.class, () -> PodcastManifests.audioOnly(original));
    }

    @Test
    public void hlsStartsWithSeparateAudioRendition() throws Exception {
        HlsPlaylist original = hls("#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID=\"audio\",NAME=\"English\","
                + "DEFAULT=YES,URI=\"audio.m3u8\"\n" + MUXED_HLS);
        HlsMultivariantPlaylist filtered = PodcastManifests.audioOnly(original);

        assertEquals(1, filtered.mediaPlaylistUrls.size());
        assertEquals(Uri.parse("https://example.com/audio.m3u8"), filtered.variants.get(0).url);
    }

    @Test
    public void hlsRejectsMuxedMasterAndUntypedMediaPlaylist() throws Exception {
        HlsPlaylist muxed = hls(MUXED_HLS);
        HlsPlaylist media = hls("#EXT-X-TARGETDURATION:10\n#EXTINF:10,\nsegment.ts\n#EXT-X-ENDLIST\n");

        assertThrows(PodcastManifests.Unavailable.class, () -> PodcastManifests.audioOnly(muxed));
        assertThrows(PodcastManifests.Unavailable.class, () -> PodcastManifests.audioOnly(media));
    }

    private static DashManifest dash(String period) throws Exception {
        return new DashManifestParser().parse(BASE, bytes(
                "<MPD mediaPresentationDuration=\"PT10S\"><Period>" + period + "</Period></MPD>"));
    }

    private static HlsPlaylist hls(String body) throws Exception {
        return new HlsPlaylistParser().parse(BASE, bytes("#EXTM3U\n" + body));
    }

    private static ByteArrayInputStream bytes(String input) {
        return new ByteArrayInputStream(input.getBytes(StandardCharsets.UTF_8));
    }
}
