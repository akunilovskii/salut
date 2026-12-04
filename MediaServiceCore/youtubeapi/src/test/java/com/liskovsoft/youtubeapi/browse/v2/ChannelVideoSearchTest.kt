package com.liskovsoft.youtubeapi.browse.v2

import com.google.gson.Gson
import com.google.gson.JsonParser
import com.liskovsoft.googlecommon.common.converters.regexp.typeadapter.RegExpTypeAdapter
import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup
import com.liskovsoft.youtubeapi.browse.v2.gen.BrowseResult
import com.liskovsoft.youtubeapi.browse.v2.gen.ContinuationResult
import com.liskovsoft.youtubeapi.browse.v2.gen.getChannelSearchItems
import com.liskovsoft.youtubeapi.browse.v2.gen.getChannelSearchTab
import com.liskovsoft.youtubeapi.browse.v2.gen.getChannelSearchToken
import com.liskovsoft.youtubeapi.common.models.impl.mediagroup.ChannelSearchMediaGroup
import com.liskovsoft.youtubeapi.common.models.impl.mediagroup.MediaGroupOptions
import com.liskovsoft.youtubeapi.utils.ChannelId
import com.liskovsoft.youtubeapi.utils.UtilsService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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
        val searchWrapper = tabs.first { it.asJsonObject.has("expandableTabRenderer") }.asJsonObject
        val search = searchWrapper.getAsJsonObject("expandableTabRenderer")
        val content = search.getAsJsonObject("content")
        val sections = content.getAsJsonObject("sectionListRenderer").getAsJsonArray("contents")
        val home = tabs[0].asJsonObject.getAsJsonObject("tabRenderer")
        val homeContent = content.deepCopy()
        val homeSections = homeContent.getAsJsonObject("sectionListRenderer").getAsJsonArray("contents")
        val homeVideo = homeSections[0].asJsonObject.getAsJsonObject("itemSectionRenderer")
            .getAsJsonArray("contents")[0].asJsonObject.getAsJsonObject("videoRenderer")
        homeVideo.addProperty("videoId", "homeVideo01")
        home.add("content", homeContent)
        val foreignSection = sections[0].asJsonObject.deepCopy()
        val foreignVideo = foreignSection.getAsJsonObject("itemSectionRenderer")
            .getAsJsonArray("contents")[0].asJsonObject.getAsJsonObject("videoRenderer")
        foreignVideo.addProperty("videoId", "foreign0001")
        foreignVideo.getAsJsonObject("ownerText").getAsJsonArray("runs")[0].asJsonObject
            .getAsJsonObject("navigationEndpoint").getAsJsonObject("browseEndpoint")
            .addProperty("browseId", "UC0000000000000000000000")
        sections.add(foreignSection)

        val options = MediaGroupOptions.create(MediaGroup.TYPE_CHANNEL_UPLOADS,
            channelSearchId = "UCa8RiU2st_48AA4WscbwYVQ")
        val gson = Gson()
        val wrapped = searchWrapper.deepCopy()
        for (renderer in listOf("expandableTabRenderer", "tabRenderer")) {
            searchWrapper.remove("expandableTabRenderer")
            searchWrapper.remove("tabRenderer")
            searchWrapper.add(renderer, wrapped.get("expandableTabRenderer"))
            val browse = gson.fromJson(response, BrowseResult::class.java)
            val tab = browse.getChannelSearchTab("UCa8RiU2st_48AA4WscbwYVQ")!!
            assertNull(browse.getChannelSearchTab("UC0000000000000000000000"))
            val first: MediaGroup = ChannelSearchMediaGroup(tab.getChannelSearchItems(),
                tab.getChannelSearchToken(), options, false)
            val ids = first.mediaItems.orEmpty().map { it?.videoId }
            assertEquals("uAnqcJr389M", ids.first())
            assertFalse(ids.contains("homeVideo01"))
            assertFalse(ids.contains("foreign0001"))
            assertNotNull(first.nextPageKey)
        }

        val directVideo = sections[1].asJsonObject.getAsJsonObject("itemSectionRenderer")
            .getAsJsonArray("contents")[0]
        val directForeign = foreignSection.getAsJsonObject("itemSectionRenderer")
            .getAsJsonArray("contents")[0]
        val continuation = gson.fromJson(
            """{"onResponseReceivedEndpoints":[{"appendContinuationItemsAction":{"continuationItems":[
                $directForeign, $directVideo,
                {"continuationItemRenderer":{"continuationEndpoint":{"continuationCommand":{"token":"next"}}}}
            ]}}]}""", ContinuationResult::class.java)
        val second: MediaGroup = ChannelSearchMediaGroup(continuation.getChannelSearchItems(),
            continuation.getChannelSearchToken(), options, false)
        assertEquals(listOf("OGl4WwkeIjE"), second.mediaItems.orEmpty().map { it?.videoId })
        assertEquals("next", second.nextPageKey)
    }

    @Test
    fun resolvesCanonicalIdWhenHandlePageHasNoChannelCanonicalLink() {
        val id = "UCa8RiU2st_48AA4WscbwYVQ"
        val html = """<link rel="canonical" href="https://www.youtube.com/@example">
            <script>{"channelMetadataRenderer":{"title":"Example","externalId":"$id"}}</script>"""
        val channel = RegExpTypeAdapter<ChannelId>(ChannelId::class.java)
            .read(html.byteInputStream())
        assertEquals(id, channel.channelId)
        assertEquals(true, UtilsService.isCanonicalChannelId(channel.channelId))
    }
}
