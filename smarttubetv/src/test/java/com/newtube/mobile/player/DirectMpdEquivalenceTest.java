package com.newtube.mobile.player;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.assertThrows;

import android.app.Application;
import android.net.Uri;

import androidx.media3.exoplayer.dash.manifest.AdaptationSet;
import androidx.media3.common.C;
import androidx.media3.exoplayer.dash.manifest.DashManifest;
import androidx.media3.exoplayer.dash.manifest.DashManifestParser;
import androidx.media3.exoplayer.dash.manifest.Period;
import androidx.media3.exoplayer.dash.manifest.Representation;
import androidx.media3.exoplayer.hls.playlist.HlsMultivariantPlaylist;
import androidx.media3.exoplayer.hls.playlist.HlsPlaylist;
import androidx.media3.exoplayer.hls.playlist.HlsPlaylistParser;

import com.liskovsoft.mediaserviceinterfaces.data.MediaFormat;
import com.liskovsoft.mediaserviceinterfaces.data.MediaItemFormatInfo;
import com.liskovsoft.youtubeapi.common.helpers.AppClient;
import com.liskovsoft.youtubeapi.formatbuilders.mpdbuilder.YouTubeMPDBuilder;
import com.liskovsoft.youtubeapi.service.data.YouTubeMediaItemFormatInfo;
import com.liskovsoft.youtubeapi.videoinfo.models.VideoInfo;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;
import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlPullParserFactory;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * NEWTUBE(open-cpu): the recorded-events manifest (DirectMpd) must be the manifest the printed
 * and parsed XML gives: same pull events as KXmlParser reports for the text, and the same parsed
 * DashManifest, on real /player responses and on variants that reach the other branches
 * (past-live SegmentTemplate, dubbed/DRC audio sets, escaped caption names), while anything the
 * text round trip could alter is declined.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, manifest = Config.NONE, application = Application.class)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class DirectMpdEquivalenceTest {
    private static final Uri BASE = Uri.parse("https://youtube.com/generated.mpd");
    private static final File FIXTURES =
            new File("../MediaServiceCore/youtubeapi/src/test/resources/video_info/player_2026_09");

    @Test
    public void realResponsesGiveTheSameEventsAndManifest() throws Exception {
        File[] files = FIXTURES.listFiles((dir, name) -> name.endsWith(".json"));
        assertNotNull("fixtures at " + FIXTURES.getAbsolutePath(), files);
        assertTrue(files.length >= 4);
        for (File file : files) {
            String json = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
            assertEquivalent(file.getName(), info(file.getName(), json));
        }
    }

    @Test
    public void pastLiveDubbedAndEscapedVariantsGiveTheSameManifest() throws Exception {
        String json = new String(Files.readAllBytes(new File(FIXTURES, "visionos_dQw4w9WgXcQ.json")
                .toPath()), StandardCharsets.UTF_8);

        // Past live stream: live=1 media urls make the builder write a dynamic MPD with
        // SegmentTemplate/SegmentTimeline, which the static parser then forces static.
        assertEquivalent("past-live", info("past-live",
                json.replace("videoplayback?expire", "videoplayback?live=1&expire")));

        // Dubbed and original audio tracks: label, lang and Role per language set.
        JSONObject root = new JSONObject(json);
        JSONArray formats = root.getJSONObject("streamingData").getJSONArray("adaptiveFormats");
        String[] tags = {"acont%3Doriginal%3Alang%3Den", "acont%3Ddubbed-auto%3Alang%3Des-419",
                "acont%3Ddescriptive%3Alang%3Den", "acont%3Dsecondary%3Alang%3Dfr"};
        int audio = 0;
        for (int i = 0; i < formats.length(); i++) {
            JSONObject format = formats.getJSONObject(i);
            if (format.getString("mimeType").startsWith("audio/")) {
                format.put("url", format.getString("url") + "&xtags=" + tags[audio++ % tags.length]);
            }
        }
        // Caption names with every character XML has to escape, and non-ASCII.
        JSONArray tracks = root.getJSONObject("captions").getJSONObject("playerCaptionsTracklistRenderer")
                .getJSONArray("captionTracks");
        tracks.getJSONObject(0).put("name", new JSONObject().put("simpleText", "A & B <c> \"d\" 'e' ñ ç ü"));
        assertEquivalent("dubbed+escaped", info("dubbed", root.toString()));
    }

    @Test
    public void textTheXmlRoundTripCouldAlterIsDeclined() throws Exception {
        String json = new String(Files.readAllBytes(new File(FIXTURES, "visionos_gFM-BL_0YvI.json")
                .toPath()), StandardCharsets.UTF_8);
        JSONObject root = new JSONObject(json);
        root.getJSONObject("captions").getJSONObject("playerCaptionsTracklistRenderer")
                .getJSONArray("captionTracks").getJSONObject(0)
                .put("name", new JSONObject().put("simpleText", "tab\there"));
        assertNull(DirectMpd.record(info("tab", root.toString())));

        JSONObject emoji = new JSONObject(json);
        emoji.getJSONObject("captions").getJSONObject("playerCaptionsTracklistRenderer")
                .getJSONArray("captionTracks").getJSONObject(0)
                .put("name", new JSONObject().put("simpleText", "flag 🇪🇸"));
        assertNull(DirectMpd.record(info("emoji", emoji.toString())));
    }

    @Test
    public void manifestsTheTextRouteRejectsFailTheDirectRouteToo() throws Exception {
        // bitrate 0 is printed as bandwidth="" -> Integer.parseInt("") in media3, on both routes.
        String json = new String(Files.readAllBytes(new File(FIXTURES, "visionos_aqz-KE-bpKQ.json")
                .toPath()), StandardCharsets.UTF_8).replace("\"bitrate\":", "\"bitrateGone\":");
        MediaItemFormatInfo info = info("no-bitrate", json);
        String xml = describeOrError(() -> parseXml(info));
        String direct = describeOrError(() -> parseDirect(info));
        assertTrue(xml, xml.startsWith("error "));
        assertEquals(xml, direct);
    }

    private static void assertEquivalent(String label, MediaItemFormatInfo info) throws Exception {
        assertEquals(label + " events", xmlEvents(info), directEvents(info));
        String xml = describeOrError(() -> parseXml(info));
        String direct = describeOrError(() -> parseDirect(info));
        assertTrue(label + ": " + xml, xml.startsWith("mpd "));
        assertEquals(label + " manifest", xml, direct);
    }

    private interface ManifestSource {
        Object get() throws Exception;
    }

    private static String describeOrError(ManifestSource source) {
        try {
            Object result = source.get();
            if (!(result instanceof Object[])) {
                return "null";
            }
            Object[] parsed = (Object[]) result;
            return describe((DashManifest) parsed[0]) + " wasDynamic=" + parsed[1];
        } catch (Exception e) {
            return "error " + e.getClass().getName();
        }
    }

    private static Object[] parseXml(MediaItemFormatInfo info) throws Exception {
        InputStream mpd = info.createMpdStream();
        Media3SourceFactory.StaticDashManifestParser parser = new Media3SourceFactory.StaticDashManifestParser();
        DashManifest manifest = parser.parse(BASE, mpd);
        return new Object[]{manifest, parser.wasDynamic()};
    }

    private static Object[] parseDirect(MediaItemFormatInfo info) throws Exception {
        DirectMpd.Recorder recorder = DirectMpd.record(info);
        assertNotNull("declined", recorder);
        Media3SourceFactory.StaticDashManifestParser parser = new Media3SourceFactory.StaticDashManifestParser();
        DashManifest manifest = parser.parse(recorder.replay(), BASE);
        return new Object[]{manifest, parser.wasDynamic()};
    }

    /** What KXmlParser reports for the printed document, indentation whitespace left out. */
    private static List<String> xmlEvents(MediaItemFormatInfo info) throws Exception {
        XmlPullParser xpp = XmlPullParserFactory.newInstance().newPullParser();
        xpp.setInput(info.createMpdStream(), null);
        return events(xpp, true);
    }

    private static List<String> directEvents(MediaItemFormatInfo info) throws Exception {
        DirectMpd.Recorder recorder = DirectMpd.record(info);
        assertNotNull("declined", recorder);
        return events(recorder.replay(), false);
    }

    private static List<String> events(XmlPullParser xpp, boolean skipIndentation) throws Exception {
        List<String> events = new ArrayList<>();
        int type;
        while ((type = xpp.next()) != XmlPullParser.END_DOCUMENT) {
            if (type == XmlPullParser.TEXT) {
                if (skipIndentation && xpp.isWhitespace()) {
                    continue;
                }
                events.add("text " + xpp.getText() + " name=" + xpp.getName() + " depth=" + xpp.getDepth());
            } else if (type == XmlPullParser.START_TAG) {
                StringBuilder event = new StringBuilder("start " + xpp.getName() + " ns=" + xpp.getNamespace()
                        + " depth=" + xpp.getDepth() + " text=" + xpp.getText());
                for (int i = 0; i < xpp.getAttributeCount(); i++) {
                    event.append(" [").append(xpp.getAttributeNamespace(i)).append('|')
                            .append(xpp.getAttributeName(i)).append('=').append(xpp.getAttributeValue(i))
                            .append(" lookup=").append(xpp.getAttributeValue(null, xpp.getAttributeName(i)))
                            .append(']');
                }
                events.add(event.toString());
            } else if (type == XmlPullParser.END_TAG) {
                events.add("end " + xpp.getName() + " depth=" + xpp.getDepth() + " text=" + xpp.getText());
            } else {
                events.add("other " + type);
            }
        }
        return events;
    }

    private static MediaItemFormatInfo info(String name, String json) throws Exception {
        // Retrofit/JsonPath are not on this module's compile classpath: the real converter,
        // reflectively (JsonPathConverterFactory -> JsonPathResponseBodyConverter.convert).
        Class<?> factoryType = Class.forName(
                "com.liskovsoft.googlecommon.common.converters.jsonpath.converter.JsonPathConverterFactory");
        Object factory = factoryType.getMethod("create").invoke(null);
        Method bodyConverter = null;
        for (Method m : factoryType.getMethods()) {
            if (m.getName().equals("responseBodyConverter")) bodyConverter = m;
        }
        Object converter = bodyConverter.invoke(factory, VideoInfo.class, null, null);
        VideoInfo info = (VideoInfo) converter.getClass().getMethod("convert", InputStream.class)
                .invoke(converter, new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8)));
        info.setClient(name.startsWith("tvhtml5") ? AppClient.TV_TIZEN : AppClient.VISIONOS);
        return YouTubeMediaItemFormatInfo.from(info);
    }

    private static String describe(DashManifest manifest) {
        StringBuilder sb = new StringBuilder();
        sb.append("mpd dynamic=").append(manifest.dynamic).append(" dur=").append(manifest.durationMs)
                .append(" minBuf=").append(manifest.minBufferTimeMs).append(" ast=")
                .append(manifest.availabilityStartTimeMs).append(" mup=").append(manifest.minUpdatePeriodMs)
                .append(" tsb=").append(manifest.timeShiftBufferDepthMs).append(" spd=")
                .append(manifest.suggestedPresentationDelayMs).append(" pub=").append(manifest.publishTimeMs)
                .append(" loc=").append(manifest.location).append(" utc=").append(manifest.utcTiming)
                .append(" svc=").append(manifest.serviceDescription).append(" prog=")
                .append(manifest.programInformation).append(" periods=").append(manifest.getPeriodCount())
                .append('\n');
        for (int p = 0; p < manifest.getPeriodCount(); p++) {
            Period period = manifest.getPeriod(p);
            sb.append(" period id=").append(period.id).append(" start=").append(period.startMs)
                    .append(" events=").append(period.eventStreams.size()).append(" asset=")
                    .append(period.assetIdentifier).append(" durUs=").append(manifest.getPeriodDurationUs(p))
                    .append('\n');
            for (AdaptationSet set : period.adaptationSets) {
                sb.append("  set id=").append(set.id).append(" type=").append(set.type)
                        .append(" acc=").append(set.accessibilityDescriptors)
                        .append(" ess=").append(set.essentialProperties)
                        .append(" sup=").append(set.supplementalProperties).append('\n');
                for (Representation r : set.representations) {
                    sb.append("   rep ").append(r.getClass().getSimpleName()).append(" rev=")
                            .append(r.revisionId).append(" pto=").append(r.presentationTimeOffsetUs)
                            .append(" format=").append(r.format).append(" fmtHash=").append(r.format.hashCode())
                            .append(" label=").append(r.format.label).append(" labels=").append(r.format.labels)
                            .append(" role=").append(r.format.roleFlags).append(" sel=")
                            .append(r.format.selectionFlags).append(" container=")
                            .append(r.format.containerMimeType).append(" fps=").append(r.format.frameRate)
                            .append(" avg=").append(r.format.averageBitrate).append(" peak=")
                            .append(r.format.peakBitrate).append(" ch=").append(r.format.channelCount)
                            .append(" acc=").append(r.format.accessibilityChannel)
                            .append(" drm=").append(r.format.drmInitData)
                            .append(" meta=").append(r.format.metadata)
                            .append(" cryptoType=").append(r.format.cryptoType)
                            .append(" inband=").append(r.inbandEventStreams)
                            .append(" ess=").append(r.essentialProperties)
                            .append(" sup=").append(r.supplementalProperties)
                            .append(" cacheKey=").append(r.getCacheKey())
                            .append(" formatFields=").append(fields(r.format));
                    for (androidx.media3.exoplayer.dash.manifest.BaseUrl base : r.baseUrls) {
                        sb.append(" base=").append(base.url).append('|').append(base.serviceLocation)
                                .append('|').append(base.priority).append('|').append(base.weight);
                    }
                    androidx.media3.exoplayer.dash.manifest.RangedUri init = r.getInitializationUri();
                    androidx.media3.exoplayer.dash.manifest.RangedUri index = r.getIndexUri();
                    sb.append(" init=").append(init != null ? init.resolveUriString("") + "@" + init.start + "+" + init.length : null);
                    sb.append(" index=").append(index != null ? index.resolveUriString("") + "@" + index.start + "+" + index.length : null);
                    androidx.media3.exoplayer.dash.DashSegmentIndex segIndex = r.getIndex();
                    sb.append(" segIndex=").append(segIndex != null ? segIndex.getClass().getSimpleName()
                            + ":" + segIndex.isExplicit() : null);
                    sb.append('\n');
                }
            }
        }
        return sb.toString();
    }

    /** Every instance field of a media3 value object, reflectively (arrays expanded). */
    private static String fields(Object value) {
        if (value == null) {
            return "null";
        }
        StringBuilder sb = new StringBuilder("{");
        for (Class<?> type = value.getClass(); type != null && type != Object.class; type = type.getSuperclass()) {
            for (java.lang.reflect.Field field : type.getDeclaredFields()) {
                if (java.lang.reflect.Modifier.isStatic(field.getModifiers())) {
                    continue;
                }
                try {
                    field.setAccessible(true);
                    Object v = field.get(value);
                    String text = v instanceof Object[] ? java.util.Arrays.deepToString((Object[]) v)
                            : v instanceof byte[] ? java.util.Arrays.toString((byte[]) v)
                            : String.valueOf(v);
                    sb.append(field.getName()).append('=').append(text).append(';');
                } catch (ReflectiveOperationException | RuntimeException e) {
                    sb.append(field.getName()).append("=?;");
                }
            }
        }
        return sb.append('}').toString();
    }

    private static final Uri PODCAST_BASE = Uri.parse("https://example.com/manifest");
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

    @Test
    public void generatedLiveFallbackKeepsDynamicAudioAndOrdinaryVideo() throws Exception {
        String mpd = liveDash(VIDEO_DASH + AUDIO_DASH);
        DashManifest ordinary = Media3SourceFactory.generatedLiveDashParser(false).parse(PODCAST_BASE, bytes(mpd));
        DashManifest podcast = Media3SourceFactory.generatedLiveDashParser(true).parse(PODCAST_BASE, bytes(mpd));

        assertTrue(ordinary.dynamic);
        assertTrue(podcast.dynamic);
        assertEquals(ordinary.availabilityStartTimeMs, podcast.availabilityStartTimeMs);
        assertEquals(ordinary.minUpdatePeriodMs, podcast.minUpdatePeriodMs);
        assertEquals(ordinary.timeShiftBufferDepthMs, podcast.timeShiftBufferDepthMs);
        assertEquals(C.TRACK_TYPE_VIDEO, ordinary.getPeriod(0).adaptationSets.get(0).type);
        assertEquals(2, ordinary.getPeriod(0).adaptationSets.size());
        assertEquals(1, podcast.getPeriod(0).adaptationSets.size());
        assertEquals(C.TRACK_TYPE_AUDIO, podcast.getPeriod(0).adaptationSets.get(0).type);
        assertEquals("audio", podcast.getPeriod(0).adaptationSets.get(0).representations.get(0).format.id);
    }

    @Test
    public void generatedLiveFallbackRejectsVideoOnlyForPodcast() throws Exception {
        String mpd = liveDash(VIDEO_DASH);
        assertTrue(Media3SourceFactory.generatedLiveDashParser(false).parse(PODCAST_BASE, bytes(mpd)).dynamic);
        assertThrows(PodcastManifests.Unavailable.class,
                () -> Media3SourceFactory.generatedLiveDashParser(true).parse(PODCAST_BASE, bytes(mpd)));
    }

    @Test
    public void generatedPodcastManifestSkipsVideoBeforeReadingItsSegmentMetadata() throws Exception {
        String json = Files.readString(new File(FIXTURES, "visionos_dQw4w9WgXcQ.json").toPath());
        MediaItemFormatInfo original = info("generated-podcast", json);
        List<MediaFormat> formats = new ArrayList<>();
        for (MediaFormat format : original.getAdaptiveFormats()) {
            if (format.getMimeType().startsWith("video/")) {
                formats.add((MediaFormat) java.lang.reflect.Proxy.newProxyInstance(
                        MediaFormat.class.getClassLoader(), new Class<?>[] {MediaFormat.class},
                        (proxy, method, args) -> {
                            if (method.getName().equals("getMimeType")) return format.getMimeType();
                            throw new AssertionError("Podcast touched video metadata: " + method.getName());
                        }));
            } else {
                formats.add(format);
            }
        }
        MediaItemFormatInfo guarded = (MediaItemFormatInfo) java.lang.reflect.Proxy.newProxyInstance(
                MediaItemFormatInfo.class.getClassLoader(), new Class<?>[] {MediaItemFormatInfo.class},
                (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "getAdaptiveFormats": return formats;
                        case "isLive": return true;
                        case "getSegmentDurationUs": return 2_000_000;
                        default: return method.invoke(original, args);
                    }
                });

        try (InputStream xml = YouTubeMPDBuilder.fromAudio(guarded).build()) {
            assertNotNull(xml);
            DashManifest manifest = new DashManifestParser().parse(PODCAST_BASE, xml);
            assertTrue(manifest.dynamic);
            List<AdaptationSet> sets = manifest.getPeriod(0).adaptationSets;
            assertTrue(!sets.isEmpty());
            for (AdaptationSet set : sets) {
                assertEquals(C.TRACK_TYPE_AUDIO, set.type);
            }
        }
    }

    private static String liveDash(String tracks) {
        return "<MPD type=\"dynamic\" availabilityStartTime=\"2026-11-29T00:00:00Z\""
                + " minimumUpdatePeriod=\"PT5S\" timeShiftBufferDepth=\"PT30S\">"
                + "<Period start=\"PT0S\">" + tracks + "</Period></MPD>";
    }

    private static DashManifest dash(String period) throws Exception {
        return new DashManifestParser().parse(PODCAST_BASE, bytes(
                "<MPD mediaPresentationDuration=\"PT10S\"><Period>" + period + "</Period></MPD>"));
    }

    private static HlsPlaylist hls(String body) throws Exception {
        return new HlsPlaylistParser().parse(PODCAST_BASE, bytes("#EXTM3U\n" + body));
    }

    private static ByteArrayInputStream bytes(String input) {
        return new ByteArrayInputStream(input.getBytes(StandardCharsets.UTF_8));
    }
}
