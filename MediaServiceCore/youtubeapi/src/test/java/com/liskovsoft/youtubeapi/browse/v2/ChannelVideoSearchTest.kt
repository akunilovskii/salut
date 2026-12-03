package com.liskovsoft.youtubeapi.browse.v2

import com.google.gson.Gson
import com.google.gson.JsonParser
import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup
import com.liskovsoft.youtubeapi.browse.v2.gen.BrowseResult
import com.liskovsoft.youtubeapi.browse.v2.gen.ContinuationResult
import com.liskovsoft.youtubeapi.common.models.impl.mediagroup.BrowseMediaGroup
import com.liskovsoft.youtubeapi.common.models.impl.mediagroup.ContinuationMediaGroup
import com.liskovsoft.youtubeapi.common.models.impl.mediagroup.MediaGroupOptions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ChannelVideoSearchTest {
    @Test
    fun keepsOnlyChannelVideosAndRetainsTheContinuation() {
        val resource = "browse/tv/2026.02.21_channel_search.json"
        val response = javaClass.classLoader!!.getResourceAsStream(resource)!!
            .bufferedReader().use { JsonParser.parseReader(it).asJsonObject }
        val tabs = response.getAsJsonObject("contents")
            .getAsJsonObject("twoColumnBrowseResultsRenderer").getAsJsonArray("tabs")
        val sections = tabs.first { it.asJsonObject.has("expandableTabRenderer") }.asJsonObject
            .getAsJsonObject("expandableTabRenderer").getAsJsonObject("content")
            .getAsJsonObject("sectionListRenderer").getAsJsonArray("contents")
        val foreignSection = sections[0].asJsonObject.deepCopy()
        val foreignVideo = foreignSection.getAsJsonObject("itemSectionRenderer")
            .getAsJsonArray("contents")[0].asJsonObject.getAsJsonObject("videoRenderer")
        foreignVideo.addProperty("videoId", "foreign0001")
        foreignVideo.getAsJsonObject("shortBylineText").getAsJsonArray("runs")[0].asJsonObject
            .getAsJsonObject("navigationEndpoint").getAsJsonObject("browseEndpoint")
            .addProperty("browseId", "UC0000000000000000000000")
        sections.add(foreignSection)

        val options = MediaGroupOptions.create(MediaGroup.TYPE_CHANNEL_UPLOADS,
            channelSearchId = "UCa8RiU2st_48AA4WscbwYVQ")
        val gson = Gson()
        val first: MediaGroup = BrowseMediaGroup(gson.fromJson(response, BrowseResult::class.java), options)
        val firstIds = first.mediaItems.orEmpty().map { it?.videoId }
        assertEquals("uAnqcJr389M", firstIds.first())
        assertFalse(firstIds.contains("foreign0001"))
        assertNotNull(first.nextPageKey)

        val continuation = gson.fromJson(
            """{"onResponseReceivedActions":[{"appendContinuationItemsAction":{"continuationItems":[
                $foreignSection, ${sections[1]},
                {"continuationItemRenderer":{"continuationEndpoint":{"continuationCommand":{"token":"next"}}}}
            ]}}]}""", ContinuationResult::class.java)
        val second: MediaGroup = ContinuationMediaGroup(continuation, options)
        assertEquals(listOf("OGl4WwkeIjE"), second.mediaItems.orEmpty().map { it?.videoId })
        assertEquals("next", second.nextPageKey)
    }
}
