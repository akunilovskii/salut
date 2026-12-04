package com.liskovsoft.youtubeapi.utils

import android.net.Uri
import android.util.LruCache
import com.liskovsoft.googlecommon.common.helpers.RetrofitHelper

internal object UtilsService {
    private val mUtilsApi = RetrofitHelper.create(UtilsApi::class.java)
    private val channelIds = LruCache<String, String>(64)
    private val channelIdPattern = Regex("UC[A-Za-z0-9_-]{22}")

    @JvmStatic
    fun isCanonicalChannelId(id: String?): Boolean = id != null && channelIdPattern.matches(id)

    /**
     * "@name" comes from an @handle link (youtube.com/@MrBeast2) and from the legacy
     * /c/name and /user/name links (there the "@" only marks it as unresolved). Try the handle
     * page first: the bare youtube.com/name a handle used to be sent to is a 404 for most
     * handles, which left those links on an empty channel page. Then the legacy forms.
     */
    @JvmStatic
    fun canonicalChannelId(channelId: String?): String? {
        if (channelId == null || !channelId.startsWith("@")) return channelId

        channelIds.get(channelId)?.let { return it }
        val name = Uri.encode(channelId.substring(1))

        for (path in listOf("@$name", name, "c/$name", "user/$name")) {
            val resolved = try {
                RetrofitHelper.get(mUtilsApi.canonicalChannelId(path), false)?.channelId
            } catch (e: Exception) {
                null
            }
            if (resolved != null && isCanonicalChannelId(resolved)) {
                channelIds.put(channelId, resolved)
                return resolved
            }
        }

        return null
    }
}
