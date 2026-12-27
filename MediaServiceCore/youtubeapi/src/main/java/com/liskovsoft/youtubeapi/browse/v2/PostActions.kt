package com.liskovsoft.youtubeapi.browse.v2

import com.google.gson.JsonObject
import com.liskovsoft.googlecommon.common.converters.gson.WithGson
import com.liskovsoft.googlecommon.common.helpers.DefaultHeaders
import com.liskovsoft.googlecommon.common.helpers.RetrofitHelper
import com.liskovsoft.youtubeapi.comments.CommentsApiParams.Proto
import com.liskovsoft.youtubeapi.comments.CommentWriteAnswers
import com.liskovsoft.youtubeapi.common.helpers.PostDataHelper
import com.liskovsoft.youtubeapi.service.YouTubeSignInService
import com.liskovsoft.youtubeapi.utils.UtilsService
import retrofit2.Call
import retrofit2.http.*
import java.net.URLEncoder

@WithGson
internal interface PostActionApi {
    @Headers("Content-Type: application/json", "User-Agent: " + DefaultHeaders.USER_AGENT_WEB,
        "Referer: https://www.youtube.com/")
    @POST fun send(@Url url: String, @Body body: String): Call<JsonObject?>
}

object PostActions {
    private val api = RetrofitHelper.create(PostActionApi::class.java)

    private fun send(path: String, payload: JsonObject, write: Boolean = false): JsonObject {
        val service = YouTubeSignInService.instance()
        val signed = service.isSigned()
        if (signed) service.checkAuth()
        check(!write || signed)
        val body = PostDataHelper.createQueryWeb(payload.toString().removeSurrounding("{", "}"))
        val call = api.send("https://www.youtube.com$path", body)
        return checkNotNull(RetrofitHelper.getWithErrors(call, signed))
    }

    private fun encoded(value: Proto, urlSafe: Boolean = true): String {
        val bytes = value.bytes.readByteString()
        return URLEncoder.encode(if (urlSafe) bytes.base64Url() else bytes.base64(), "UTF-8")
    }

    internal fun discussionToken(channel: String, post: String, newest: Boolean): String {
        val thread = Proto()
        if (newest) thread.varint(6, 1)
        thread.varint(15, 2).string(29, post).string(30, channel)
        val section = Proto().message(4, thread).string(8, "comments-section")
        val data = encoded(Proto().string(2, "posts").message(53, section))
        val page = Proto().string(2, "FEcomment_post_detail_page_web_top_level").string(3, data)
        return encoded(Proto().message(80226972, page), false)
    }

    @JvmStatic fun comments(channel: String, post: String, newest: Boolean, cursor: String?, watch: Boolean): PostDiscussion {
        val token = cursor ?: discussionToken(checkNotNull(UtilsService.canonicalChannelId(channel)), post, newest)
        val path = if (watch && cursor != null) "/youtubei/v1/next" else "/youtubei/v1/browse"
        return PostDiscussion.parse(send(path, JsonObject().apply { addProperty("continuation", token) }))
    }

    @JvmStatic fun submit(params: String, message: String, reply: Boolean): Boolean {
        val body = JsonObject().apply {
            addProperty(if (reply) "createReplyParams" else "createCommentParams", params)
            addProperty("commentText", message)
        }
        val path = if (reply) "create_comment_reply" else "create_comment"
        val result = send("/youtubei/v1/comment/$path", body, true)
        CommentWriteAnswers.createdComment(result)
        return true
    }

    @JvmStatic fun vote(channel: String, post: ChannelPosts.Post, poll: PostPoll, index: Int): PostPoll {
        val id = checkNotNull(UtilsService.canonicalChannelId(channel))
        check(poll.canVote(index))
        val answer = send(checkNotNull(poll.path(index)), checkNotNull(poll.payload(index)), true)
        val updated = ChannelProfileParser.find(answer, "pollRenderer")
        if (updated != null) {
            val result = PostPoll(updated)
            if (result.selected == index) return result
        }
        // Reload the post itself. Never display the speculative percentages on an unconfirmed tap.
        val detail = Proto().string(2, id).string(3, post.id).string(11, id)
        val root = send("/youtubei/v1/browse", JsonObject().apply {
            addProperty("browseId", "FEpost_detail")
            addProperty("params", encoded(Proto().message(56, detail)))
        })
        return ChannelPosts.parse(root).posts.first { it.id == post.id }.poll
    }
}
