package com.liskovsoft.youtubeapi.next.v2

import com.google.gson.Gson
import com.google.gson.JsonParser
import com.liskovsoft.googlecommon.common.helpers.YouTubeHelper
import com.liskovsoft.youtubeapi.common.models.impl.mediagroup.SuggestionsGroup
import com.liskovsoft.youtubeapi.next.v2.gen.WatchNextResult
import com.liskovsoft.youtubeapi.next.v2.gen.WatchNextResultContinuation
import com.liskovsoft.youtubeapi.next.v2.impl.MediaItemMetadataImpl
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * NEWTUBE(related-more): the TV /next pivot (anonymous TVHTML5, 2026-09-30) is 10 shelves of 3 videos
 * whose section list has a continuation of its own - the next 10 shelves - while no shelf has one.
 * The phone pages the LAST related row at the end of its list, so that row must carry the key.
 */
@RunWith(RobolectricTestRunner::class)
class SuggestionsSectionContinuationTest {
    private val pivotFixture = "next/v2/next_tv_pivot_2026.09.30.json"
    private val continuationFixture = "next/v2/next_tv_pivot_continuation_2026.09.30.json"

    @After
    fun tearDown() {
        WatchNextGates.suggestionsSectionContinuation = false
    }

    @Test
    fun lastRowCarriesThePivotContinuation() {
        WatchNextGates.suggestionsSectionContinuation = true

        val rows = MediaItemMetadataImpl(load(pivotFixture, WatchNextResult::class.java)).suggestions

        assertNotNull(rows)
        assertEquals(10, rows!!.size)
        assertEquals(30, rows.sumOf { it?.mediaItems?.size ?: 0 })
        rows.dropLast(1).forEach { assertNull("only the last row pages the section list", it?.nextPageKey) }
        assertEquals(pivotToken(), rows.last()?.nextPageKey)
        assertEquals("the key the controller's continuation reads", pivotToken(), YouTubeHelper.extractNextKey(rows.last()))
    }

    @Test
    fun withoutTheGateNoRowCanBeContinued() {
        val rows = MediaItemMetadataImpl(load(pivotFixture, WatchNextResult::class.java)).suggestions

        assertEquals(10, rows!!.size)
        rows.forEach { assertNull("upstream behaviour: the shelves have no key of their own", it?.nextPageKey) }
    }

    @Test
    fun theContinuationIsTheNextThirtyRelatedVideos() {
        WatchNextGates.suggestionsSectionContinuation = true

        val rows = MediaItemMetadataImpl(load(pivotFixture, WatchNextResult::class.java)).suggestions!!
        val firstPageIds = rows.flatMap { row -> row?.mediaItems?.map { it?.videoId } ?: emptyList() }.toSet()

        val next = SuggestionsGroup.from(load(continuationFixture, WatchNextResultContinuation::class.java), rows.last())

        assertNotNull(next)
        val items = next!!.mediaItems!!
        assertEquals(30, items.size)
        assertTrue("new videos, not the first page again", items.none { it?.videoId in firstPageIds })
        assertEquals(rows.last()?.title, next.title)
        assertNull("the TV pivot has one continuation page: the list ends there", next.nextPageKey)
    }

    @Test
    fun readsStructuredAndLegacyDescriptionFromWatchNext() {
        val legacy = MediaItemMetadataImpl(load("next/v2/next_2024.02.08.json", WatchNextResult::class.java))
        assertTrue(legacy.structuredDescription!!.text.startsWith("Persona 3 Reload"))
        assertEquals(legacy.description, legacy.structuredDescription!!.text)

        val next = Gson().fromJson("""
            {"engagementPanels":[{"engagementPanelSectionListRenderer":{
              "targetId":"engagement-panel-structured-description",
              "content":{"structuredDescriptionContentRenderer":{"items":[{
                "expandableVideoDescriptionBodyRenderer":{"attributedDescriptionBodyText":{
                  "content":"🎬 Bold\n\nChannel 1:23",
                  "styleRuns":[{"startIndex":3,"length":4,"weight":"FONT_WEIGHT_BOLD"},
                    {"startIndex":1,"length":2,"italic":true}],
                  "commandRuns":[{"startIndex":9,"length":7,"onTap":{"innertubeCommand":{
                    "browseEndpoint":{"browseId":"UC7eAfUjR9gdIjoaoQaS0W-A"}}}},
                    {"startIndex":17,"length":4,"onTap":{"innertubeCommand":{
                    "watchEndpoint":{"videoId":"abcdefghijk","startTimeSeconds":83}}}}]
                }}
              }]}}
            }}]}
        """.trimIndent(), WatchNextResult::class.java)
        val description = MediaItemMetadataImpl(next).structuredDescription!!
        assertEquals("🎬 Bold\n\nChannel 1:23", description.text)
        assertEquals(3, description.runs.size)
        assertEquals("Bold", description.runs[0].let { description.text.substring(it.start(), it.end()) })
        assertEquals("UC7eAfUjR9gdIjoaoQaS0W-A", description.runs[1].channelId())
        assertEquals(83, description.runs[2].seconds())
    }

    @Test
    fun archiveLabelSurvivesTheBareRelativeDate() {
        val next = Gson().fromJson("""
            {"contents":{"singleColumnWatchNextResults":{"results":{"results":{"contents":[
              {"itemSectionRenderer":{"contents":[{"videoMetadataRenderer":{
                "videoId":"zj4rg9i_ZVo",
                "publishedTimeText":{"runs":[{"text":"Streamed live 3 hours ago"}]},
                "dateText":{"accessibility":{"accessibilityData":{"label":"3 hours ago"}}}
              }}]}}
            ]}}}}}
        """.trimIndent(), WatchNextResult::class.java)
        val metadata = MediaItemMetadataImpl(next)
        assertEquals("3 hours ago", metadata.relativePublishedDate)
        assertTrue(metadata.isLiveArchive)
        assertTrue(!com.liskovsoft.mediaserviceinterfaces.data.MediaItemMetadata.hasArchiveLabel("3 hours ago"))
        assertTrue(!com.liskovsoft.mediaserviceinterfaces.data.MediaItemMetadata.hasArchiveLabel("Premieres in 3 hours"))
    }

    private fun pivotToken(): String {
        val json = JsonParser.parseString(read(pivotFixture)).asJsonObject
        return json.getAsJsonObject("contents").getAsJsonObject("singleColumnWatchNextResults")
            .getAsJsonObject("pivot").getAsJsonObject("sectionListRenderer")
            .getAsJsonArray("continuations")[0].asJsonObject
            .getAsJsonObject("nextContinuationData").get("continuation").asString
    }

    private fun <T> load(path: String, clazz: Class<T>): T = Gson().fromJson(read(path), clazz)

    private fun read(path: String): String =
        javaClass.classLoader!!.getResourceAsStream(path)!!.bufferedReader().use { it.readText() }
}
