package com.liskovsoft.youtubeapi.utils

import com.liskovsoft.googlecommon.common.converters.regexp.RegExp

internal class ChannelId {
    /**
     * <link rel="canonical" href="https://www.youtube.com/channel/UCsIEFXNO4bxh0hW3-_z2-0g">
     */
    @RegExp(
        """<link\b[^>]*\brel=["']canonical["'][^>]*\bhref=["']https://www\.youtube\.com/channel/(UC[A-Za-z0-9_-]{22})["']""",
        """<meta\b[^>]*\bitemprop=["']channelId["'][^>]*\bcontent=["'](UC[A-Za-z0-9_-]{22})["']""",
        """"channelMetadataRenderer"\s*:\s*\{[^{}]*?"externalId"\s*:\s*"(UC[A-Za-z0-9_-]{22})""""
    )
    var channelId: String? = null
        private set
}
