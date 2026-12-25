package com.liskovsoft.youtubeapi.browse.v2

import com.liskovsoft.googlecommon.common.helpers.RetrofitHelper
import com.liskovsoft.youtubeapi.common.helpers.AppClient
import com.liskovsoft.youtubeapi.utils.UtilsService
import com.liskovsoft.youtubeapi.browse.v2.ChannelProfileParser.at

object PostsSource {
    private val api = RetrofitHelper.create(BrowseApi::class.java)
    private fun read(query: String) = checkNotNull(RetrofitHelper.get(api.getChannelProfile(query), false))

    @JvmStatic fun params(channel: String): String {
        val id = checkNotNull(UtilsService.canonicalChannelId(channel))
        val tab = ChannelPosts.tab(read(BrowseApiHelper.getChannelQuery(AppClient.WEB, id))) ?: return ""
        return checkNotNull(at(tab, "endpoint", "browseEndpoint", "params")).asString
    }

    @JvmStatic fun load(channel: String, params: String, token: String?): ChannelPosts {
        if (token != null) {
            val root = read(BrowseApiHelper.getContinuationQuery(AppClient.WEB, token))
            return ChannelPosts.parse(ChannelProfileParser.find(root, "continuationItems"))
        }
        val id = checkNotNull(UtilsService.canonicalChannelId(channel))
        val root = read(BrowseApiHelper.getChannelQuery(AppClient.WEB, id, params))
        return ChannelPosts.parse(at(ChannelPosts.tab(root), "content"))
    }
}
