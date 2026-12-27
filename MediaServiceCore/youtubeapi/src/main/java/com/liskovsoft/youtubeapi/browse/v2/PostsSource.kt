package com.liskovsoft.youtubeapi.browse.v2

import com.liskovsoft.googlecommon.common.helpers.RetrofitHelper
import com.liskovsoft.youtubeapi.common.helpers.AppClient
import com.liskovsoft.youtubeapi.utils.UtilsService
import com.liskovsoft.youtubeapi.browse.v2.ChannelProfileParser.at

object PostsSource {
    private val api = RetrofitHelper.create(BrowseApi::class.java)
    private fun read(query: String) = checkNotNull(RetrofitHelper.get(api.getChannelProfile(query), false))

    @JvmStatic fun clips(channel: String, shorts: Boolean, token: String?): ChannelClips {
        val id = checkNotNull(UtilsService.canonicalChannelId(channel))
        val query = when {
            token != null -> BrowseApiHelper.getContinuationQuery(AppClient.WEB, token)
            shorts -> BrowseApiHelper.getChannelShortsQuery(AppClient.WEB, id)
            else -> BrowseApiHelper.getChannelLiveQuery(AppClient.WEB, id)
        }
        val hide = com.liskovsoft.youtubeapi.service.internal.MediaServiceData.instance()
            .isContentHidden(com.liskovsoft.youtubeapi.service.internal.MediaServiceData.CONTENT_UPCOMING_CHANNEL)
        return ChannelClips.parse(read(query), shorts, token != null, hide).apply { this.channel = id }
    }

    @JvmStatic fun params(channel: String, preview: Boolean): String {
        val id = checkNotNull(UtilsService.canonicalChannelId(channel))
        val query = BrowseApiHelper.getChannelQuery(AppClient.WEB, id)
        val tab = ChannelPosts.tab(PostActions.browse(query, false, "tabs", preview)) ?: return ""
        return checkNotNull(at(tab, "endpoint", "browseEndpoint", "params")).asString
    }

    @JvmStatic fun load(channel: String, params: String, token: String?, signedCursor: Boolean,
                        preview: Boolean): ChannelPosts {
        val id = checkNotNull(UtilsService.canonicalChannelId(channel))
        fun page(signed: Boolean): ChannelPosts {
            val client = if (signed) AppClient.TV else AppClient.WEB
            val root = when {
                token != null -> PostActions.browse(BrowseApiHelper.getContinuationQuery(client, token),
                    signed, "postsMore", preview)
                signed -> PostActions.resolve("channel/$id/posts", "posts", preview)
                else -> PostActions.browse(BrowseApiHelper.getChannelQuery(client, id, params),
                    false, "posts", preview)
            }
            val content = when {
                token != null -> ChannelProfileParser.find(root, "continuationItems")
                    ?: at(root, "continuationContents")
                signed -> {
                    val contents = at(root, "contents")
                    val tabs = ChannelProfileParser.find(contents, "tabs")
                    if (tabs == null) contents else {
                        val selected = tabs.asJsonArray.firstOrNull { at(it, "tabRenderer", "selected")?.asBoolean == true }
                        at(selected, "tabRenderer", "content")
                    }
                }
                else -> at(ChannelPosts.tab(root), "content")
            }
            val page = ChannelPosts.parse(content)
            if (signed) {
                check(page.posts.isNotEmpty() || token != null)
                page.signed = true
                page.posts.forEach { it.poll.authMode = "oauthTV" }
            }
            return page
        }
        if (token != null) return page(signedCursor)
        if (com.liskovsoft.youtubeapi.service.YouTubeSignInService.instance().isSigned()) {
            try {
                return page(true)
            } catch (e: Exception) {
                if (Thread.currentThread().isInterrupted || e is InterruptedException) throw e
                if (preview) android.util.Log.d("PostRead", "stage=posts auth=oauthTV type=" + e.javaClass.simpleName)
            }
        }
        return page(false)
    }
}
