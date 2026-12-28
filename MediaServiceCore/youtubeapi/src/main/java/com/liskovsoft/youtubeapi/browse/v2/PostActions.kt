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
import com.liskovsoft.googlecommon.common.helpers.AccountPostRequest
import retrofit2.Call
import retrofit2.http.*
import com.google.gson.JsonParser

@WithGson
internal interface PostActionApi {
    @Headers("User-Agent: " + DefaultHeaders.USER_AGENT_WEB)
    @GET("https://www.youtube.com/post/{post}") fun detail(@Path("post") post: String): Call<okhttp3.ResponseBody>

    @Headers("Content-Type: application/json")
    @POST fun oauth(@Url url: String, @Body body: String, @HeaderMap headers: Map<String, String>,
                    @Tag mode: AccountPostRequest): Call<JsonObject?>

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

    private fun tvCall(path: String, query: String, owner: String? = null): Call<JsonObject?> {
        val tag = synchronized(YouTubeSignInService.instance()) {
            requireOAuth()
            if (owner == null) AccountPostRequest() else {
                check(owner == ChannelStateService.accountKey())
                val auth = RetrofitOkHttpHelper.authHeaders
                AccountPostRequest(owner, auth["Authorization"], auth["X-Goog-Pageid"])
            }
        }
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
            tag)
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
        var denied = false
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
                    val source = detail(post, preview) {
                        val direct = PostDiscussion.detail(it)
                        denied = denied || direct.closed
                        direct.next != null
                    }
                    val thread = source?.let { PostDiscussion.detail(it) }
                    denied = denied || thread?.closed == true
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
                denied = denied || section.closed || first.closed
                val selected = if (newest) {
                    val sort = checkNotNull(first.newestToken ?: section.newestToken)
                    page(sort, if (first.newestToken != null) first.newestUsesWatch else section.newestUsesWatch)
                } else first
                selected.createParams = selected.createParams ?: first.createParams ?: section.createParams
                selected.count = selected.count ?: first.count ?: section.count
                selected
            }
            result.bindPost(post.id)
            result.closed = result.closed || denied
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

    @JvmStatic fun submit(target: PostCommentWrite, message: String, debug: Boolean): PostDiscussion {
        val reply = target.reply
        val path = if (reply) "create_comment_reply" else "create_comment"
        var status = 0
        try {
            check(message.isNotBlank())
            val body = JsonObject().apply {
                addProperty(if (reply) "createReplyParams" else "createCommentParams", target.params)
                addProperty("commentText", message)
            }
            val query = PostDataHelper.createQueryTV(body.toString().removeSurrounding("{", "}"))
            val response = tvCall("comment/$path", query, target.owner).execute()
            status = response.code()
            response.errorBody()?.close()
            val answer = checkNotNull(response.body())
            check(response.isSuccessful && target.confirmed(answer))
            val created = CommentWriteAnswers.createdComment(answer)
            val result = PostDiscussion()
            val id = created.id
            if (id != null && target.belongsToBranch(id) && !created.message.isNullOrBlank()) {
                result.rows.add(PostDiscussion.Row().also {
                    it.id = id
                    it.message = created.message
                    it.author = created.authorName
                    it.avatar = created.authorPhoto
                    it.published = created.publishedDate
                })
            }
            return result
        } catch (e: Exception) {
            failure(debug, "oauthTV.$path", status, "none", e)
            throw e
        }
    }
}
