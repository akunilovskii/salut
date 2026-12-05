package com.liskovsoft.youtubeapi.innertube.impl

import com.google.gson.Gson
import com.liskovsoft.mediaserviceinterfaces.data.MediaFormat
import com.liskovsoft.sharedutils.TestHelpers
import com.liskovsoft.youtubeapi.innertube.models.PlayerResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaItemFormatInfoImplTest {
    @Test
    fun broadcastSignalsSeparateActiveReplayUpcomingAndUpload() {
        fun broadcast(details: String, status: String, start: String?, end: String? = null, liveNow: Boolean? = null) =
            MediaItemFormatInfoImpl(Gson().fromJson("""
                {"playabilityStatus":{"status":"$status"},"videoDetails":$details,
                 "microformat":{"playerMicroformatRenderer":{"liveBroadcastDetails":{
                    "startTimestamp":${Gson().toJson(start)}, "endTimestamp":${Gson().toJson(end)}, "isLiveNow":$liveNow
                 }}}}
            """.trimIndent(), PlayerResult::class.java)).getLiveBroadcast()
        val start = "2024-10-05T10:30:00Z"
        val live = broadcast("""{"isLiveContent":true}""", "OK", start, liveNow = true)
        val replay = broadcast("""{"isLiveContent":true,"isPostLiveDvr":true}""", "OK", start)
        val upcoming = broadcast("""{"isLiveContent":true}""", "LIVE_STREAM_OFFLINE", "2099-10-05T10:30:00Z")
        val unconfirmed = broadcast("""{"isLiveContent":true}""", "OK", start)
        val scheduled = broadcast("""{"isLiveContent":true,"isUpcoming":true}""", "OK", start, liveNow = false)
        val ixbtArchive = broadcast("""{"isLiveContent":true}""", "OK",
            "2026-12-03T17:03:06+00:00", "2026-12-03T22:41:21+00:00", false)
        val ixbtRecent = broadcast("""{"isLiveContent":true}""", "OK",
            "2026-12-04T18:01:22+00:00", "2026-12-04T21:06:44+00:00", false)
        val upload = broadcast("""{"isLiveContent":false}""", "OK", null)
        assertEquals(com.liskovsoft.mediaserviceinterfaces.data.LiveBroadcast.State.LIVE, live.state())
        assertEquals(com.liskovsoft.mediaserviceinterfaces.data.LiveBroadcast.State.ENDED, replay.state())
        assertEquals(0L, replay.endTimeMs())
        assertEquals(java.time.Instant.parse("2026-12-03T22:41:21Z").toEpochMilli(), ixbtArchive.endTimeMs())
        assertEquals(java.time.Instant.parse("2026-12-04T21:06:44Z").toEpochMilli(), ixbtRecent.endTimeMs())
        assertEquals(com.liskovsoft.mediaserviceinterfaces.data.LiveBroadcast.State.UPCOMING, upcoming.state())
        assertEquals(com.liskovsoft.mediaserviceinterfaces.data.LiveBroadcast.State.UPCOMING, scheduled.state())
        assertEquals(com.liskovsoft.mediaserviceinterfaces.data.LiveBroadcast.State.UNKNOWN, unconfirmed.state())
        assertEquals(com.liskovsoft.mediaserviceinterfaces.data.LiveBroadcast.State.UNKNOWN, upload.state())
    }

    @Test
    fun sabrResponsePreservesFormatMetadataAndPrefersSabr() {
        val formatInfo = MediaItemFormatInfoImpl(
            parsePlayerResponse("player/web/2025.11.10_player_sabr_only.json")
        )
        val audioFormat = formatInfo.getAdaptiveFormats()
            ?.firstOrNull { it.getAudioTrackId() != null }

        assertTrue(formatInfo.containsSabrFormats())
        assertFalse(formatInfo.containsDashFormats())
        assertNotNull(audioFormat)
        assertNotNull(audioFormat?.getXtags())
        assertNotNull(audioFormat?.getAudioTrackId())
    }

    @Test
    fun responseWithoutSabrEndpointRetainsDashFallback() {
        val response = parsePlayerResponse("player/web/2025.11.10_player_regular.json")
        val dashFormat = response.streamingData?.adaptiveFormats
            ?.first { it.mimeType?.startsWith("video/") == true }
            ?.copy(
                url = "https://example.com/videoplayback",
                cipher = null,
                signatureCipher = null
            )
        val withoutSabrEndpoint = response.copy(
            streamingData = response.streamingData?.copy(
                adaptiveFormats = listOfNotNull(dashFormat),
                serverAbrStreamingUrl = null
            )
        )
        val formatInfo = MediaItemFormatInfoImpl(withoutSabrEndpoint)

        assertFalse(formatInfo.containsSabrFormats())
        assertTrue(formatInfo.containsDashFormats())
        assertEquals(MediaFormat.FORMAT_TYPE_DASH, formatInfo.getAdaptiveFormats()?.first()?.getFormatType())
    }

    @Test
    fun responseWithoutUstreamerConfigRetainsDashFallback() {
        val response = parsePlayerResponse("player/web/2025.11.10_player_regular.json")
        val dashFormat = response.streamingData?.adaptiveFormats
            ?.first { it.mimeType?.startsWith("video/") == true }
            ?.copy(
                url = "https://example.com/videoplayback",
                cipher = null,
                signatureCipher = null
            )
        val withoutUstreamerConfig = response.copy(
            streamingData = response.streamingData?.copy(
                adaptiveFormats = listOfNotNull(dashFormat),
                serverAbrStreamingUrl = "https://example.com/sabr"
            ),
            playerConfig = response.playerConfig?.copy(
                mediaCommonConfig = response.playerConfig.mediaCommonConfig?.copy(
                    mediaUstreamerRequestConfig = null
                )
            )
        )
        val formatInfo = MediaItemFormatInfoImpl(withoutUstreamerConfig)

        assertFalse(formatInfo.containsSabrFormats())
        assertTrue(formatInfo.containsDashFormats())
        assertEquals(MediaFormat.FORMAT_TYPE_DASH, formatInfo.getAdaptiveFormats()?.first()?.getFormatType())
    }

    private fun parsePlayerResponse(path: String) =
        Gson().fromJson(TestHelpers.readResource(path), PlayerResult::class.java)
}
