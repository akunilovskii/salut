package com.liskovsoft.youtubeapi.browse.v2

import com.google.gson.Gson
import com.liskovsoft.youtubeapi.common.models.gen.ItemWrapper
import com.liskovsoft.youtubeapi.common.models.impl.mediaitem.WrapperMediaItem
import com.liskovsoft.youtubeapi.browse.v2.gen.BrowseResultTV
import com.liskovsoft.youtubeapi.browse.v2.gen.MusicChannelHeaderResult
import com.liskovsoft.youtubeapi.browse.v2.gen.getAvatarUrl
import com.liskovsoft.youtubeapi.browse.v2.gen.getTabs
import com.liskovsoft.youtubeapi.common.models.gen.ItemWrapper
import com.liskovsoft.youtubeapi.common.models.impl.mediaitem.WrapperMediaItem
import com.liskovsoft.youtubeapi.panel.gen.PanelResult
import com.liskovsoft.youtubeapi.panel.getChannelId
import com.liskovsoft.youtubeapi.rss.YouTubeRssParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * NEWTUBE(feed-avatars): offline parsing of the two avatar sources of the Home/Subscriptions cards:
 * the channel column of the TV Subscriptions page, and the header of a channel's YouTube Music page.
 */
@RunWith(RobolectricTestRunner::class)
class ChannelAvatarParsingTest {
    private val gson = Gson()

    @Test
    fun subscriptionsPageListsEveryChannelWithItsAvatar() {
        for (fixture in listOf("browse/tv/2026.02.21_subscriptions.json", "browse/tv/2025.10.31_subscriptions.json")) {
            val result = gson.fromJson(readResource(fixture), BrowseResultTV::class.java)
            val tabs = result.getTabs()!!

            val generation = SubscribedChannelAvatars.generation()
            SubscribedChannelAvatars.put(tabs, generation)
            val avatars = SubscribedChannelAvatars.get()!!

            // Every tab but "All subscriptions" (and any non-channel tab) is a channel.
            assertTrue("$fixture: ${avatars.size} of ${tabs.size} tabs", avatars.size >= tabs.size - 2)
            avatars.forEach { (channelId, url) ->
                assertTrue(channelId, Regex("UC[\\w-]{22}").matches(channelId))
                assertTrue(url, url.startsWith("https://") && (url.contains("ggpht.com") || url.contains("googleusercontent.com")))
            }
        }
    }

    @Test
    fun staleResponseIsNotKeptAfterAnAccountChange() {
        val result = gson.fromJson(readResource("browse/tv/2026.02.21_subscriptions.json"), BrowseResultTV::class.java)
        val generation = SubscribedChannelAvatars.generation()

        SubscribedChannelAvatars.onAccountChanged(null)
        SubscribedChannelAvatars.put(result.getTabs(), generation)

        assertNull(SubscribedChannelAvatars.get())
    }

    @Test
    fun regularChannelGetsItsYouTubeAvatar() {
        val header = gson.fromJson(readResource("browse/music/2026.10.20_channel_header_visual.json"), MusicChannelHeaderResult::class.java)

        // The same image YouTube's own channel page shows for Marques Brownlee.
        val url = header.getAvatarUrl()
        assertNotNull(url)
        assertTrue(url!!, url.startsWith("https://yt3.googleusercontent.com/qu4TmIaYUlS41-dJ9gZ7DUR3nilvmB5_11i6"))
    }

    @Test
    fun artistChannelGetsTheArtistPhoto() {
        val header = gson.fromJson(readResource("browse/music/2026.10.20_channel_header_immersive.json"), MusicChannelHeaderResult::class.java)

        assertNotNull(header.getAvatarUrl())
    }

    @Test
    fun homeTileKeepsTheChannelCountAndAgeFromASingleRow() {
        val wrapper = gson.fromJson("""
            {"tileRenderer":{"metadata":{"tileMetadataRenderer":{"lines":[{"lineRenderer":{"items":[
                {"lineItemRenderer":{"text":{"simpleText":"Channel 42"}}},
                {"lineItemRenderer":{"text":{"simpleText":" \u00a0 "}}},
                {"lineItemRenderer":{}},
                {"lineItemRenderer":{"text":{"simpleText":"21K","accessibility":{"accessibilityData":{"label":"21 thousand views"}}}}},
                {"lineItemRenderer":{"text":{"simpleText":" \u00a0 "}}},
                {"lineItemRenderer":{"text":{"simpleText":"4h ago","accessibility":{"accessibilityData":{"label":"4 hours ago"}}}}}
            ]}}]}}}}
        """.trimIndent(), ItemWrapper::class.java)

        val info = requireNotNull(WrapperMediaItem(wrapper).getVideoCardInfo())
        assertEquals("Channel 42", info.channelName)
        assertEquals("21K", info.viewCount)
        assertEquals("21 thousand views", info.spokenViewCount)
        assertEquals("4h ago", info.details.toString())
    }

    @Test
    fun homeTileMenuNamesTheChannel() {
        // A signed-in Home tile's long-press menu (get_panel), whose "Go to channel" item is the
        // only place the tile's channel is.
        val panel = gson.fromJson(readResource("browse/tv/2026.09.20_engagementPanel.json"), PanelResult::class.java)

        assertEquals("UC5A0PgkH6vndkzWBBUnRuxw", panel.content!!.getChannelId())
    }

    @Test
    fun tvHomeTileKeepsCompactSubtitleColumnsSeparate() {
        val separator = "  \u00a0  "
        for ((name, count, age) in listOf(
            Triple("Anton Petrov", "19K", "3h ago"),
            Triple("Weights & Wonders", "331K", "2d ago")
        )) {
            val raw = listOf(name, count, age).joinToString(separator)
            val tile = gson.fromJson("""{
                "tileRenderer": {
                    "contentType": "TILE_CONTENT_TYPE_VIDEO",
                    "onSelectCommand": {"watchEndpoint": {"videoId": "test"}},
                    "metadata": {"tileMetadataRenderer": {"lines": [
                        {"lineRenderer": {"items": [{"lineItemRenderer": {"text":
                            {"runs": [{"text": "$name"}, {"text": "$separator"},
                                      {"text": "$count"}, {"text": "$separator"}, {"text": "$age"}]}}}]}}
                    ]}}
                }
            }""", ItemWrapper::class.java)
            val item = WrapperMediaItem(tile)
            assertEquals(raw, item.getSecondTitle().toString())
            val metadata = item.getVideoCardInfo()!!
            assertEquals(name, metadata.channelName)
            assertEquals(count, metadata.viewCount)
            assertEquals(age, metadata.details.toString())
        }
    }

    @Test
    fun gridVideoInfoAndRssFallbackRetainTheirFields() {
        val grid = gson.fromJson("""{
            "playlistVideoRenderer": {
                "videoId": "test",
                "shortBylineText": {"simpleText": "Odds AnD EnDs"},
                "videoInfo": {"runs": [{"text": "880 views"}, {"text": " • "}, {"text": "3 months ago"}]}
            }
        }""", ItemWrapper::class.java)
        val gridInfo = WrapperMediaItem(grid).getVideoCardInfo()!!
        assertEquals("Odds AnD EnDs", gridInfo.channelName)
        assertEquals("880 views", gridInfo.viewCount)
        assertEquals("3 months ago", gridInfo.details.toString())

        val feed = """<feed xmlns:yt="http://www.youtube.com/xml/schemas/2015"
            xmlns:media="http://search.yahoo.com/mrss/">
          <entry><yt:videoId>test</yt:videoId><author>
            <name>RSS channel</name>
          </author>
            <published>2025-01-12T15:00:00+00:00</published>
            <media:group>
              <media:community>
                <media:statistics views="19000"/>
              </media:community>
            </media:group>
          </entry>
          <entry><yt:videoId>missing</yt:videoId></entry>
        </feed>"""
        val items = YouTubeRssParser(feed.byteInputStream()).parse()
        val rss = items[0].videoCardInfo
        assertEquals("RSS channel", rss.channelName)
        assertEquals("19K", rss.viewCount)
        assertNotNull(rss.details)
        val missing = items[1].videoCardInfo
        assertNull(missing.channelName)
        assertNull(missing.viewCount)
        assertNull(missing.details)
    }

    @Test
    fun pageWithoutHeaderHasNoAvatar() {
        assertEquals(null, gson.fromJson("{}", MusicChannelHeaderResult::class.java).getAvatarUrl())
    }

    private fun readResource(name: String): String =
        javaClass.classLoader!!.getResourceAsStream(name)!!.bufferedReader(Charsets.UTF_8).use { it.readText() }
}
