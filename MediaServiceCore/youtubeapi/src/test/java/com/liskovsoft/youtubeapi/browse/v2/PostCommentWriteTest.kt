package com.liskovsoft.youtubeapi.browse.v2

import com.google.gson.JsonParser
import com.liskovsoft.googlecommon.common.helpers.AccountPostRequest
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.junit.Assert.*
import org.junit.Test
import java.net.ProtocolException

class PostCommentWriteTest {
    private val id = "Ugkx" + "A".repeat(31)
    private val channel = "UC" + "B".repeat(22)
    private val root = "UgZ" + "C".repeat(23)
    private val post = ChannelPosts.Post(JsonParser.parseString(
        """{"postId":"$id","authorEndpoint":{"browseEndpoint":{"browseId":"$channel"}}}"""), null)
    private val page = PostDiscussion.parse(JsonParser.parseString("""
        {"contents":[{"commentsHeaderRenderer":{"createCommentParams":"server"}},
          {"commentThreadRenderer":{"comment":{"commentRenderer":{"commentId":"$root","contentText":"root",
            "createReplyParams":"server-reply"}},"replies":{"commentRepliesRenderer":{"contents":[
            {"commentRenderer":{"commentId":"$root.child","contentText":"child"}}]}}}}]}
        """).asJsonObject).apply { bindPost(id) }

    private fun target(row: PostDiscussion.Row? = null, signed: Boolean = true, current: String = "owner") =
        PostCommentWrite.forTarget(post, page, row, "owner", current, signed)

    @Test fun publicReadsBuildPostAndRootReplyBytesWithoutAnonymousCommands() {
        val row = page.rows.single()
        assertEquals("server", target()?.params)
        assertEquals("server-reply", target(row)?.params)
        page.restrictToReading()
        assertNull(row.replyParams)
        assertEquals("KgIIAFABogEjVWdreEFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUGqARhVQ0JCQkJCQkJCQkJCQkJCQkJCQkJCQkLoAgGoAwA%3D", target()?.params)
        assertEquals("IhpVZ1pDQ0NDQ0NDQ0NDQ0NDQ0NDQ0NDQ0NDQyoCCABQAaIBI1Vna3hBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBqgEYVUNCQkJCQkJCQkJCQkJCQkJCQkJCQkJC2AEA6AEA2gIA4gIA6AIBqAMA", target(row)?.params)
        assertEquals(target(row)?.params, target(row.children.single())?.params)
        assertNull(target(row, signed = false))
        assertNull(target(current = "other"))
        assertNull(target(signed = false))
        val invalid = ChannelPosts.Post(JsonParser.parseString(
            """{"postId":"$id","authorEndpoint":{"browseEndpoint":{"browseId":"not-a-channel"}}}"""), null)
        assertNull(PostCommentWrite.forTarget(invalid, page, null, "owner", "owner", true))
        row.id = "invalid"
        assertNull(target(row))
        page.bindPost("other")
        assertNull(target())
    }

    @Test fun closedDiscussionOrDeniedReplyCannotAcquireWriteTarget() {
        val blocked = PostDiscussion.parse(JsonParser.parseString("""
            {"contents":[{"commentsHeaderRenderer":{"canComment":false}},
              {"commentRenderer":{"commentId":"$root","contentText":"closed"}}]}
            """).asJsonObject).apply { bindPost(id) }
        assertNull(PostCommentWrite.forTarget(post, blocked, null, "owner", "owner", true))
        assertNull(PostCommentWrite.forTarget(post, blocked, blocked.rows.single(), "owner", "owner", true))
        val denied = PostDiscussion.parse(JsonParser.parseString("""
            {"contents":[{"commentRenderer":{"commentId":"$root","contentText":"locked",
                "replyButton":{"buttonRenderer":{"isDisabled":true}}}}]}
            """).asJsonObject).apply { bindPost(id) }
        assertNull(target(denied.rows.single()))
        assertNotNull(target())
    }

    @Test fun onlyConfirmedReplyInThisBranchCanBeShownWithoutLosingPagination() {
        val row = page.rows.single()
        val reply = target(row.children.single())!!
        assertFalse(reply.confirmed(JsonParser.parseString("""{"commentRenderer":{"commentId":"other"}}""").asJsonObject))
        assertFalse(reply.confirmed(JsonParser.parseString("""{"actionResult":{"status":"STATUS_FAILED"}}""").asJsonObject))
        assertTrue(reply.confirmed(JsonParser.parseString("""{"actionResult":{"status":"STATUS_SUCCEEDED"}}""").asJsonObject))
        assertFalse(reply.belongsToBranch("another.reply"))
        assertTrue(reply.belongsToBranch("$root.new"))
        row.replies = "more"
        row.showPostedReply(PostDiscussion.Row().also { it.id = "$root.new" })
        assertSame(row, row.children.first().root())
        assertEquals(2, row.children.size)
        assertEquals("more", row.replies)
    }

    @Test fun postWriteChecksAccountAtDispatchAndRejectsReplay() {
        val headers = mapOf("Authorization" to "Bearer fixture", "X-Goog-Pageid" to "page")
        val tag = AccountPostRequest("owner", "Bearer fixture", "page")
        val request = Request.Builder().url("https://example.invalid/").header("Authorization", "Bearer fixture")
            .header("X-Goog-Pageid", "page").post(AccountPostRequest.oneShot("".toRequestBody()))
            .tag(AccountPostRequest::class.java, tag).build()
        assertTrue(request.body!!.isOneShot())
        assertTrue(AccountPostRequest.isWrite(request))
        assertFalse(AccountPostRequest.permitsAuthRetry(request, 401))
        val ordinary = request.newBuilder().tag(AccountPostRequest::class.java, null).build()
        assertTrue(AccountPostRequest.permitsAuthRetry(ordinary, 401))
        assertFalse(AccountPostRequest.permitsAuthRetry(ordinary, 403))
        assertFalse(AccountPostRequest.isWrite(request.newBuilder().tag(AccountPostRequest::class.java, null).build()))
        assertFalse(AccountPostRequest.isWrite(request.newBuilder().tag(AccountPostRequest::class.java, AccountPostRequest()).build()))
        assertThrows(ProtocolException::class.java) { tag.beforeSend(request, "other", true, headers) }
        assertThrows(ProtocolException::class.java) { tag.beforeSend(request, "owner", false, headers) }
        assertThrows(ProtocolException::class.java) { tag.beforeSend(request, "owner", true, headers - "X-Goog-Pageid") }
        tag.beforeSend(request, "owner", true, headers)
        assertThrows(ProtocolException::class.java) { tag.beforeSend(request, "owner", true, headers) }
    }
}
