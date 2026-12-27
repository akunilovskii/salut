package com.liskovsoft.youtubeapi.browse.v2

import com.google.gson.JsonObject
import com.liskovsoft.googlecommon.common.converters.gson.WithGson
import com.liskovsoft.googlecommon.common.helpers.DefaultHeaders
import com.liskovsoft.googlecommon.common.helpers.RetrofitHelper
import com.liskovsoft.youtubeapi.comments.CommentsApiParams.Proto
import com.liskovsoft.youtubeapi.comments.CommentWriteAnswers
import com.liskovsoft.youtubeapi.common.helpers.PostDataHelper
import com.liskovsoft.youtubeapi.service.YouTubeSignInService
import com.liskovsoft.youtubeapi.service.ChannelStateService
import com.liskovsoft.youtubeapi.utils.UtilsService
import com.liskovsoft.googlecommon.common.helpers.RetrofitOkHttpHelper
import retrofit2.Call
import retrofit2.http.*
import java.net.URLEncoder

@WithGson
internal interface PostActionApi {
    @Headers("User-Agent: " + DefaultHeaders.USER_AGENT_WEB)
    @GET("https://www.youtube.com/post/{post}") fun detail(@Path("post") post: String): Call<okhttp3.ResponseBody>

    @Headers("Content-Type: application/json")
    @POST fun oauth(@Url url: String, @Body body: String): Call<JsonObject?>

    @Headers("Content-Type: application/json", "User-Agent: " + DefaultHeaders.USER_AGENT_WEB,
        "Referer: https://www.youtube.com/")
    @POST fun send(@Url url: String, @Body body: String): Call<JsonObject?>
}

object PostActions {
    private val api = RetrofitHelper.create(PostActionApi::class.java)

    // Mobile sign-in supplies OAuth, not a browser session. Use the same authenticated
    // TV context as CommentsServiceInt for writes. Never synthesize video parameters.
    private fun requireOAuth() {
        val service = YouTubeSignInService.instance()
        check(service.isSigned())
        service.checkAuth()
        check(!RetrofitOkHttpHelper.authHeaders["Authorization"].isNullOrBlank())
    }

    private fun failure(debug: Boolean, stage: String, status: Int, missing: String, error: Exception? = null) {
        if (!debug) return
        val type = error?.javaClass?.simpleName ?: "MissingCommand"
        android.util.Log.d("PostDiscussion", "stage=$stage type=$type http=$status missing=$missing")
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
        var publicDetail: PostDiscussion? = null
        fun read(signed: Boolean, tv: Boolean = false, usePublicDetail: Boolean = false): PostDiscussion {
            val mode = if (!signed) "public" else if (tv) "oauthTV" else "oauthWEB"
            var stage = "auth"
            var status = 0
            var missing = "none"
            fun request(payload: JsonObject, useNext: Boolean = false): JsonObject {
                status = 0
                val data = payload.toString().removeSurrounding("{", "}")
                val endpoint = if (useNext) "next" else "browse"
                val url = "https://www.youtube.com/youtubei/v1/$endpoint"
                val call = if (tv) api.oauth(url, PostDataHelper.createQueryTV(data))
                           else api.send(url, PostDataHelper.createQueryWeb(data))
                // Only anonymous API requests skip the shared OAuth interceptor. A
                // continuation obtained from public HTML can still be read signed in.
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
                if (signed) requireOAuth()
                val result = if (cursor != null) {
                    stage = "continuation"
                    page(cursor, watch)
                } else {
                    stage = "detail"
                    val detail = if (!usePublicDetail) {
                        val id = checkNotNull(UtilsService.canonicalChannelId(channel))
                        PostDiscussion.detail(request(detailQuery(id, post)))
                    } else publicDetail ?: run {
                        stage = "publicDetail"
                        val response = api.detail(post).execute()
                        status = response.code()
                        response.errorBody()?.close()
                        val html = checkNotNull(response.body()).use { it.string() }
                        missing = "ytInitialData/postId"
                        PostDiscussion.publicDetail(html, post).also { publicDetail = it }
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
                    selected.createParams = selected.createParams ?: first.createParams
                        ?: detail.createParams.takeUnless { usePublicDetail }
                    selected.count = selected.count ?: first.count ?: detail.count
                    selected
                }
                if (!signed) result.restrictToReading()
                else {
                    if (cursor == null && result.createParams == null)
                        failure(debug, "$mode.loaded", status, "createCommentParams")
                    if (result.rows.isNotEmpty() && result.rows.none { it.replyParams != null })
                        failure(debug, "$mode.loaded", status, "createReplyParams")
                }
                return result
            } catch (e: Exception) {
                if (Thread.currentThread().isInterrupted || e is InterruptedException) throw e
                failure(debug, "$mode.$stage", status, missing, e)
                throw e
            }
        }
        if (!publicOnly && YouTubeSignInService.instance().isSigned()) {
            var readable: PostDiscussion? = null
            // Retry reads only. Keep each page together with its own commands.
            for (attempt in (if (cursor == null) 0 else 1)..2) {
                try {
                    val page = read(true, tv = attempt == 2, usePublicDetail = attempt != 0)
                    if (cursor != null || page.createParams != null || page.rows.any { it.replyParams != null }) return page
                    if (readable == null || readable.rows.isEmpty()) readable = page
                } catch (e: Exception) {
                    if (Thread.currentThread().isInterrupted || e is InterruptedException) throw e
                }
            }
            readable?.let { return it }
        }
        return read(false, usePublicDetail = true)
    }

    @JvmStatic fun submit(params: String, message: String, reply: Boolean, owner: String, debug: Boolean): Boolean {
        val path = if (reply) "create_comment_reply" else "create_comment"
        var status = 0
        try {
            requireOAuth()
            check(owner == ChannelStateService.accountKey() && params.isNotBlank() && message.isNotBlank())
            val body = JsonObject().apply {
                addProperty(if (reply) "createReplyParams" else "createCommentParams", params)
                addProperty("commentText", message)
            }
            val query = PostDataHelper.createQueryTV(body.toString().removeSurrounding("{", "}"))
            val response = api.oauth("https://www.youtube.com/youtubei/v1/comment/$path", query).execute()
            status = response.code()
            response.errorBody()?.close()
            CommentWriteAnswers.createdComment(checkNotNull(response.body()))
            return true
        } catch (e: Exception) {
            failure(debug, "oauthTV.$path", status, "none", e)
            throw e
        }
    }

    class VoteUnavailable : IllegalStateException()

    @JvmStatic fun vote(channel: String, post: ChannelPosts.Post, original: PostPoll, index: Int,
                        debug: Boolean): PostPoll {
        val owner = ChannelStateService.accountKey()
        var stage = "auth"
        var status = 0
        var poll = original
        fun report(outcome: String) {
            if (debug) android.util.Log.d("PostPoll", "stage=$stage auth=oauthWEB http=$status " +
                    "endpoint=${poll.endpointClass(index)} canVote=${poll.canVote(index)} result=$outcome")
        }
        fun request(path: String, payload: JsonObject): JsonObject {
            status = 0
            requireOAuth()
            check(owner == ChannelStateService.accountKey())
            val query = PostDataHelper.createQueryWeb(payload.toString().removeSurrounding("{", "}"))
            val response = api.send("https://www.youtube.com$path", query).execute()
            status = response.code()
            response.errorBody()?.close()
            return checkNotNull(response.body())
        }
        fun detail(): PostPoll {
            val id = checkNotNull(UtilsService.canonicalChannelId(channel))
            val data = request("/youtubei/v1/browse", detailQuery(id, post.id))
            val refreshed = ChannelPosts.parse(data).posts.firstOrNull { it.id == post.id }?.poll
            if (refreshed == null || refreshed.labels != original.labels) throw VoteUnavailable()
            refreshed.authMode = "oauthWEB"
            return refreshed
        }
        try {
            if (!poll.canVote(index)) {
                stage = "discovery"
                poll = detail()
                report("loaded")
                if (poll.confirms(original, index)) return poll
                if (!poll.canVote(index)) throw VoteUnavailable()
            }
            stage = "submit"
            // A tap sends one select command. A missing acknowledgement may trigger a read, never a second vote.
            val answer = request(checkNotNull(poll.path(index)), checkNotNull(poll.payload(index)))
            if (PostPoll.rejected(answer)) {
                report("rejected")
                throw IllegalStateException()
            }
            val updated = ChannelProfileParser.find(answer, "pollRenderer")
            if (updated != null) {
                val result = PostPoll(updated)
                if (result.confirms(original, index)) {
                    report("confirmed")
                    result.authMode = "oauthWEB"
                    return result
                }
            }
            report("unconfirmed")
            stage = "reload"
            val refreshed = detail()
            report(if (refreshed.confirms(original, index)) "confirmed" else "unconfirmed")
            return refreshed
        } catch (e: Exception) {
            report(e.javaClass.simpleName)
            throw e
        }
    }
}
