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
import com.liskovsoft.googlecommon.common.helpers.RetrofitOkHttpHelper
import retrofit2.Call
import retrofit2.http.*
import java.net.URLEncoder

@WithGson
internal interface PostActionApi {
    @Headers("User-Agent: " + DefaultHeaders.USER_AGENT_WEB)
    @GET("https://www.youtube.com/post/{post}") fun detail(@Path("post") post: String): Call<okhttp3.ResponseBody>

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

    private fun encoded(value: Proto): String {
        val bytes = value.bytes.readByteString()
        return URLEncoder.encode(bytes.base64Url(), "UTF-8")
    }

    private fun detailQuery(id: String, post: String) = JsonObject().apply {
        val detail = Proto().string(2, id).string(3, post).string(11, id)
        addProperty("browseId", "FEpost_detail")
        addProperty("params", encoded(Proto().message(56, detail)))
    }

    @JvmStatic fun comments(channel: String, post: String, newest: Boolean, cursor: String?,
                            watch: Boolean, publicOnly: Boolean, debug: Boolean): PostDiscussion {
        fun read(signed: Boolean): PostDiscussion {
            var stage = "auth"
            var status = 0
            var missing = "none"
            fun request(payload: JsonObject, useNext: Boolean = false): JsonObject {
                status = 0
                val body = PostDataHelper.createQueryWeb(payload.toString().removeSurrounding("{", "}"))
                val endpoint = if (useNext) "next" else "browse"
                val call = api.send("https://www.youtube.com/youtubei/v1/$endpoint", body)
                if (!signed) RetrofitOkHttpHelper.addAuthSkip(call.request())
                val response = call.execute()
                status = response.code()
                response.errorBody()?.close()
                return checkNotNull(response.body())
            }
            fun page(token: String, useNext: Boolean): PostDiscussion {
                val data = request(JsonObject().apply { addProperty("continuation", token) }, useNext)
                missing = "discussionItems/commentEntityPayload"
                val result = PostDiscussion.parse(data)
                missing = "none"
                return result
            }
            try {
                if (signed) YouTubeSignInService.instance().checkAuth()
                val result = if (cursor != null) {
                    stage = "continuation"
                    page(cursor, watch)
                } else {
                    stage = "detail"
                    val detail = if (signed) {
                        val id = checkNotNull(UtilsService.canonicalChannelId(channel))
                        PostDiscussion.detail(request(detailQuery(id, post)))
                    } else {
                        stage = "publicDetail"
                        val response = api.detail(post).execute()
                        status = response.code()
                        response.errorBody()?.close()
                        val html = checkNotNull(response.body()).use { it.string() }
                        missing = "ytInitialData/postId"
                        PostDiscussion.publicDetail(html, post)
                    }
                    missing = "commentsContinuation"
                    val token = checkNotNull(detail.next)
                    missing = "none"
                    stage = "discussion"
                    val first = page(token, detail.nextUsesWatch)
                    val selected = if (newest) {
                        stage = "sort"
                        missing = "newestContinuation"
                        val sort = checkNotNull(first.newestToken ?: detail.newestToken)
                        missing = "none"
                        page(sort, if (first.newestToken != null) first.newestUsesWatch else detail.newestUsesWatch)
                    } else first
                    selected.createParams = selected.createParams ?: first.createParams ?: detail.createParams
                    selected.count = selected.count ?: first.count ?: detail.count
                    selected
                }
                if (!signed) result.restrictToReading()
                return result
            } catch (e: Exception) {
                if (debug) {
                    val mode = if (signed) "signed" else "public"
                    android.util.Log.d("PostDiscussion",
                        "stage=$mode.$stage type=${e.javaClass.simpleName} http=$status missing=$missing")
                }
                throw e
            }
        }
        if (!publicOnly && YouTubeSignInService.instance().isSigned()) {
            try {
                return read(true)
            } catch (e: Exception) {
                if (Thread.currentThread().isInterrupted || e is InterruptedException) throw e
            }
        }
        return read(false)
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
        val root = send("/youtubei/v1/browse", detailQuery(id, post.id))
        return ChannelPosts.parse(root).posts.first { it.id == post.id }.poll
    }
}
