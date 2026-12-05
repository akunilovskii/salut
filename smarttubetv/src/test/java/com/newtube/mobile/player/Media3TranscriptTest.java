package com.newtube.mobile.player;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.app.Application;

import androidx.media3.common.Format;
import androidx.media3.common.MimeTypes;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;

import java.nio.charset.StandardCharsets;
import java.util.List;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, manifest = Config.NONE, application = Application.class)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class Media3TranscriptTest {
    @Test public void rollingSnapshotsKeepOnlyNewSpeechAtItsFirstSourceTime() {
        var snapshots = List.of(cue(23_000, 25_000, "Good morning. How are you?"),
                cue(25_000, 25_010, "How are you?"),
                cue(25_010, 28_000, "How are you? It is a pleasure."),
                cue(28_000, 28_010, "It is a pleasure."),
                cue(28_010, 30_000, "It is a pleasure. Thank you."),
                cue(42_000, 44_000, "Thank you."),
                cue(44_000, 45_000, "Thank you."));
        Format format = new Format.Builder().setSampleMimeType(MimeTypes.APPLICATION_TTML).build();
        StringBuilder ttml = new StringBuilder("<tt xmlns=\"http://www.w3.org/ns/ttml\"><body><div>");
        for (var snapshot : snapshots) {
            ttml.append("<p begin=\"").append(snapshot.startMs()).append("ms\" end=\"")
                    .append(snapshot.endMs()).append("ms\">").append(snapshot.text()).append("</p>");
        }
        ttml.append("</div></body></tt>");
        var parsed = Media3SourceFactory.parseTranscript(format, ttml.toString().getBytes(StandardCharsets.UTF_8));
        assertEquals(snapshots, parsed);
        assertEquals(List.of(cue(23_000, 25_010, "Good morning. How are you?"),
                cue(25_010, 28_010, "It is a pleasure."),
                cue(28_010, 30_000, "Thank you."),
                cue(42_000, 44_000, "Thank you."),
                cue(44_000, 45_000, "Thank you.")), TranscriptCueNormalizer.normalize(parsed));
    }

    private static Media3SourceFactory.TranscriptCue cue(long start, long end, String text) {
        return new Media3SourceFactory.TranscriptCue(start, end, text);
    }

    @Test public void parsesTimedTextWithThePlaybackParser() {
        Format format = new Format.Builder().setSampleMimeType(MimeTypes.TEXT_VTT).build();
        String document = """
                WEBVTT

                00:00:27.000 --> 00:00:29.500
                Good morning. How are you?

                00:00:30.000 --> 00:00:31.000
                <b>Welcome</b> &amp; thanks.
                """;
        var cues = Media3SourceFactory.parseTranscript(format, document.getBytes(StandardCharsets.UTF_8));
        assertEquals(2, cues.size());
        assertEquals(new Media3SourceFactory.TranscriptCue(27_000, 29_500, "Good morning. How are you?"), cues.get(0));
        assertEquals("Welcome & thanks.", cues.get(1).text());
        assertTrue(Media3SourceFactory.parseTranscript(format, "WEBVTT\n\n".getBytes(StandardCharsets.UTF_8)).isEmpty());
        Format ttml = new Format.Builder().setSampleMimeType(MimeTypes.APPLICATION_TTML).build();
        String signedTrackPayload = """
                <tt xmlns="http://www.w3.org/ns/ttml">
                  <body><div><p begin="00:00:27.000" end="00:00:29.500">Good morning. How are you?</p></div></body>
                </tt>
                """;
        assertEquals(List.of(cues.get(0)), Media3SourceFactory.parseTranscript(
                ttml, signedTrackPayload.getBytes(StandardCharsets.UTF_8)));
    }
}
