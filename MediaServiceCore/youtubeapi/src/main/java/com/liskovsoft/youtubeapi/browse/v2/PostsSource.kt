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

    // TV may return a successful but incomplete list. Never merge its rows or cursors into WEB.
    @JvmStatic fun load(channel: String, params: String, token: String?, preview: Boolean): ChannelPosts {
        val id = checkNotNull(UtilsService.canonicalChannelId(channel))
        val query = if (token == null) BrowseApiHelper.getChannelQuery(AppClient.WEB, id, params)
                    else BrowseApiHelper.getContinuationQuery(AppClient.WEB, token)
        val root = PostActions.browse(query, false, if (token == null) "posts" else "postsMore", preview)
        return ChannelPosts.webPage(root, token != null, id, params)
    }
}
