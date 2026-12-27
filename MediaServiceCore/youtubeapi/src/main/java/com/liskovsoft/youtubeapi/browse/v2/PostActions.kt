package com.liskovsoft.youtubeapi.browse.v2

import com.google.gson.JsonObject
import com.liskovsoft.googlecommon.common.converters.gson.WithGson
import com.liskovsoft.googlecommon.common.helpers.DefaultHeaders
import com.liskovsoft.googlecommon.common.helpers.RetrofitHelper
import com.liskovsoft.youtubeapi.common.helpers.AppClient
import com.liskovsoft.youtubeapi.comments.CommentWriteAnswers
import com.liskovsoft.youtubeapi.common.helpers.PostDataHelper
import com.liskovsoft.youtubeapi.service.YouTubeSignInService
import com.liskovsoft.youtubeapi.service.ChannelStateService
import com.liskovsoft.googlecommon.common.helpers.RetrofitOkHttpHelper
import retrofit2.Call
import retrofit2.http.*
import com.google.gson.JsonParser

@WithGson
internal interface PostActionApi {
    @Headers("User-Agent: " + DefaultHeaders.USER_AGENT_WEB)
    @GET("https://www.youtube.com/post/{post}") fun detail(@Path("post") post: String): Call<okhttp3.ResponseBody>

    @Headers("Content-Type: application/json")
    @POST fun oauth(@Url url: String, @Body body: String, @HeaderMap headers: Map<String, String>,
                    @Tag mode: RetrofitOkHttpHelper.AccountPostRequest): Call<JsonObject?>

    @Headers("Content-Type: application/json", "User-Agent: " + DefaultHeaders.USER_AGENT_WEB,
        "Referer: https://www.youtube.com/")
    @POST fun send(@Url url: String, @Body body: String): Call<JsonObject?>
}

// Only discovery reads are optional. Do not catch session failures or repeat a write.
internal object PostDetailRead {
    class ReadFailure : IllegalStateException()

    @JvmStatic fun resolve(fetch: () -> JsonObject?, usable: (JsonObject) -> Boolean,
                           channel: () -> JsonObject?): JsonObject? {
        val result = try {
            fetch()
        } catch (e: ReadFailure) {
            if (Thread.currentThread().isInterrupted) throw e
            null
        } catch (e: java.io.IOException) {
            if (Thread.currentThread().isInterrupted || e is java.io.InterruptedIOException) throw e
            null
        }
        return if (result != null && usable(result)) result else channel()
    }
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

    private fun tvCall(path: String, query: String): Call<JsonObject?> {
        requireOAuth()
        val client = AppClient.TV
        check(client.isAuthSupported)
        val body = JsonParser.parseString(query).asJsonObject
        val context = body.getAsJsonObject("context").getAsJsonObject("client")
        check(context.get("clientName").asString == client.clientName)
        context.remove("visitorData")
        // The common interceptor supplies the selected account's bearer and brand Pageid.
        val headers = mapOf("User-Agent" to client.userAgent,
            "Referer" to checkNotNull(client.referer),
            "X-Youtube-Client-Name" to checkNotNull(client.innerTubeName),
            "X-Youtube-Client-Version" to client.clientVersion)
        return api.oauth("https://www.youtube.com/youtubei/v1/$path", body.toString(), headers,
            RetrofitOkHttpHelper.AccountPostRequest)
    }

    private class MissingAction : IllegalStateException()

    private fun read(call: Call<JsonObject?>, stage: String, signed: Boolean, preview: Boolean): JsonObject {
        if (!signed) RetrofitOkHttpHelper.addAuthSkip(call.request())
        val response = call.execute()
        val data = response.body()
        if (data == null || data.has("error")) {
            val error = response.errorBody()
            try {
                if (preview) {
                    val request = response.raw().request
                    val mode = if (signed) "oauthTV" else "publicWEB"
                    val fields = PostReadError.describe(error?.string() ?: data?.toString().orEmpty())
                    android.util.Log.d("PostRead", "stage=$stage auth=$mode http=${response.code()} $fields" +
                        " bearer=${request.header("Authorization") != null}" +
                        " page=${request.header("X-Goog-Pageid") != null}" +
                        " visitor=${request.header("X-Goog-Visitor-Id") != null}")
                }
            } finally {
                error?.close()
            }
            throw PostDetailRead.ReadFailure()
        }
        return data
    }

    internal fun browse(query: String, signed: Boolean, stage: String, preview: Boolean): JsonObject {
        val call = if (signed) tvCall("browse", query)
                   else api.send("https://www.youtube.com/youtubei/v1/browse", query)
        return read(call, stage, signed, preview)
    }

    // Called only for a user action. The account client never supplies feed rows or pagination.
    private fun channelThread(post: ChannelPosts.Post, preview: Boolean): JsonObject? {
        val id = post.feedChannel ?: return null
        val params = post.tabParams ?: return null
        val query = BrowseApiHelper.getChannelQuery(AppClient.TV, id, params)
        val response = browse(query, true, "actionTab", preview)
        val thread = ChannelPosts.actionThread(response.get("contents"), post.id)
        if (thread == null) failure(preview, "oauthTV.actionTab", 200, "post")
        return thread
    }

    private fun detail(post: ChannelPosts.Post, preview: Boolean, usable: (JsonObject) -> Boolean) =
        PostDetailRead.resolve({ fetchDetail(post.id, preview) }, usable) { channelThread(post, preview) }

    private fun fetchDetail(post: String, preview: Boolean): JsonObject? {
        require(post.matches(Regex("[a-zA-Z0-9_-]+")))
        val url = JsonObject().apply { addProperty("url", "https://www.youtube.com/post/$post") }
        val query = PostDataHelper.createQueryTV(url.toString().removeSurrounding("{", "}"))
        val resolved = read(tvCall("navigation/resolve_url", query), "detail.resolve", true, preview)
        val endpoint = ChannelProfileParser.at(resolved, "endpoint", "browseEndpoint")
        val browseId = ChannelProfileParser.string(ChannelProfileParser.at(endpoint, "browseId"))
        val params = ChannelProfileParser.string(ChannelProfileParser.at(endpoint, "params"))
        if (browseId == null || params == null) {
            failure(preview, "oauthTV.resolve", 200, if (browseId == null) "browseId" else "params")
            return null
        }
        val target = JsonObject().apply {
            addProperty("browseId", browseId)
            addProperty("params", params)
        }
        val root = browse(PostDataHelper.createQueryTV(target.toString().removeSurrounding("{", "}")), true, "detail", preview)
        if (ChannelProfileParser.string(ChannelProfileParser.find(root.get("contents"), "postId")) == post) return root
        failure(preview, "oauthTV.detail", 200, "post")
        return null
    }

    @JvmStatic fun comments(post: ChannelPosts.Post, newest: Boolean, cursor: String?, watch: Boolean,
                            publicOnly: Boolean, preview: Boolean): PostDiscussion {
        fun load(signed: Boolean): PostDiscussion {
            val client = if (signed) AppClient.TV else AppClient.WEB
            fun page(token: String, useNext: Boolean): PostDiscussion {
                val query = BrowseApiHelper.getContinuationQuery(client, token)
                val endpoint = if (useNext) "next" else "browse"
                val call = if (signed) tvCall(endpoint, query)
                           else api.send("https://www.youtube.com/youtubei/v1/$endpoint", query)
                return PostDiscussion.parse(read(call, "discussion", signed, preview))
            }
            val result = if (cursor != null) {
                page(cursor, watch)
            } else {
                val section = if (signed) {
                    val source = detail(post, preview) { PostDiscussion.detail(it).next != null }
                    val thread = source?.let { PostDiscussion.detail(it) }
                    if (thread == null || thread.next == null) {
                        failure(preview, "oauthTV.discovery", 200, "discussion")
                        throw MissingAction()
                    }
                    thread
                } else {
                    val response = api.detail(post.id).execute()
                    response.errorBody()?.close()
                    val html = checkNotNull(response.body()).use { it.string() }
                    PostDiscussion.publicDetail(html, post.id)
                }
                val first = page(checkNotNull(section.next), section.nextUsesWatch)
                val selected = if (newest) {
                    val sort = checkNotNull(first.newestToken ?: section.newestToken)
                    page(sort, if (first.newestToken != null) first.newestUsesWatch else section.newestUsesWatch)
                } else first
                selected.createParams = selected.createParams ?: first.createParams ?: section.createParams
                selected.count = selected.count ?: first.count ?: section.count
                selected
            }
            if (!signed) result.restrictToReading()
            else if (preview) {
                if (cursor == null && result.createParams == null)
                    failure(true, "oauthTV.loaded", 200, "createCommentParams")
                if (result.rows.isNotEmpty() && result.rows.none { it.replyParams != null })
                    failure(true, "oauthTV.loaded", 200, "createReplyParams")
            }
            return result
        }

        if (!publicOnly && YouTubeSignInService.instance().isSigned()) {
            try {
                return load(true)
            } catch (e: Exception) {
                if (Thread.currentThread().isInterrupted || e is InterruptedException || cursor != null) throw e
                if (e !is MissingAction && e !is PostDetailRead.ReadFailure) failure(preview, "oauthTV.discovery", 0, "discussion", e)
            }
        }
        check(cursor == null || publicOnly)
        return load(false)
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
            val response = tvCall("comment/$path", query).execute()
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

    @JvmStatic fun vote(post: ChannelPosts.Post, original: PostPoll, index: Int,
                        debug: Boolean, preview: Boolean): PostPoll {
        val owner = ChannelStateService.accountKey()
        var stage = "auth"
        var status = 0
        var poll = original
        fun report(outcome: String) {
            if (debug) android.util.Log.d("PostPoll", "stage=$stage auth=oauthTV http=$status " +
                    "endpoint=${poll.endpointClass(index)} canVote=${poll.canVote(index)} result=$outcome")
        }
        fun request(path: String, payload: JsonObject): JsonObject {
            status = 0
            requireOAuth()
            check(owner == ChannelStateService.accountKey())
            val query = PostDataHelper.createQueryTV(payload.toString().removeSurrounding("{", "}"))
            val response = tvCall(path.removePrefix("/youtubei/v1/"), query).execute()
            status = response.code()
            response.errorBody()?.close()
            return checkNotNull(response.body())
        }
        fun detail(): PostPoll {
            fun pollFrom(data: JsonObject?) = data?.let {
                ChannelPosts.parse(it).posts.firstOrNull { item -> item.id == post.id }?.poll
            }
            val source = PostActions.detail(post, preview) {
                val direct = pollFrom(it)
                direct != null && direct.labels == original.labels &&
                    (stage == "reload" || direct.canVote(index) || direct.confirms(original, index))
            }
            val refreshed = pollFrom(source)
            if (refreshed == null || refreshed.labels != original.labels) throw VoteUnavailable()
            refreshed.authMode = "oauthTV"
            return refreshed
        }
        try {
            if (poll.authMode != "oauthTV" || !poll.canVote(index)) {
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
                    result.authMode = "oauthTV"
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
