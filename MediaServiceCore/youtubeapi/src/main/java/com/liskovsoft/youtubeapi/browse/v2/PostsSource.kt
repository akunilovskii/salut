package com.liskovsoft.youtubeapi.browse.v2

import com.liskovsoft.googlecommon.common.helpers.RetrofitHelper
import com.liskovsoft.youtubeapi.common.helpers.AppClient
import com.liskovsoft.youtubeapi.utils.UtilsService
import com.liskovsoft.youtubeapi.browse.v2.ChannelProfileParser.at

object PostsSource {
    private val api = RetrofitHelper.create(BrowseApi::class.java)
    private fun read(query: String) = checkNotNull(RetrofitHelper.get(api.getChannelProfile(query), false))

    private fun postPage(query: String, parse: (com.google.gson.JsonObject) -> ChannelPosts): ChannelPosts {
        var signed: com.google.gson.JsonObject? = null
        if (com.liskovsoft.youtubeapi.service.YouTubeSignInService.instance().isSigned()) {
            try {
                com.liskovsoft.youtubeapi.service.YouTubeSignInService.instance().checkAuth()
                if (!com.liskovsoft.googlecommon.common.helpers.RetrofitOkHttpHelper.authHeaders["Authorization"].isNullOrBlank())
                    signed = RetrofitHelper.get(api.getChannelProfile(query))
            } catch (_: Exception) {
                // Public posts are still readable if this account cannot use WEB.
            }
        }
        val page = parse(signed ?: read(query))
        if (signed != null) page.posts.forEach { it.poll.authMode = "oauthWEB" }
        return page
    }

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

    @JvmStatic fun params(channel: String): String {
        val id = checkNotNull(UtilsService.canonicalChannelId(channel))
        val tab = ChannelPosts.tab(read(BrowseApiHelper.getChannelQuery(AppClient.WEB, id))) ?: return ""
        return checkNotNull(at(tab, "endpoint", "browseEndpoint", "params")).asString
    }

    @JvmStatic fun load(channel: String, params: String, token: String?): ChannelPosts {
        if (token != null) {
            return postPage(BrowseApiHelper.getContinuationQuery(AppClient.WEB, token)) { root ->
                ChannelPosts.parse(ChannelProfileParser.find(root, "continuationItems"))
            }
        }
        val id = checkNotNull(UtilsService.canonicalChannelId(channel))
        return postPage(BrowseApiHelper.getChannelQuery(AppClient.WEB, id, params)) { root ->
            ChannelPosts.parse(at(ChannelPosts.tab(root), "content"))
        }
    }
}
