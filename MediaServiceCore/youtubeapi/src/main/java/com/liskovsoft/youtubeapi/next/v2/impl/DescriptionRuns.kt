package com.liskovsoft.youtubeapi.next.v2.impl

import com.liskovsoft.mediaserviceinterfaces.data.MediaDescription
import com.liskovsoft.youtubeapi.common.models.gen.NavigationEndpointItem
import com.liskovsoft.youtubeapi.common.models.gen.TextItem
import com.liskovsoft.youtubeapi.common.models.gen.getText

internal fun TextItem.toMediaDescription(): MediaDescription? {
    val attributed = content?.takeUnless { it.isBlank() }
    val text = attributed ?: getText()?.takeUnless { it.isBlank() } ?: return null
    val spans = mutableListOf<MediaDescription.Run>()
    var offset = 0
    val inlineRuns = if (attributed == null) runs else null
    inlineRuns?.forEach { run ->
        val end = offset + (run?.text ?: run?.emoji?.getText()).orEmpty().length
        if (end > offset && run != null) {
            val style = flags(run.bold == true, run.italics == true, run.strikethrough == true, false)
            addRun(spans, offset, end, style, run.navigationEndpoint)
        }
        offset = end
    }
    styleRuns?.filterNotNull()?.forEach { run ->
        val range = range(text, run.startIndex, run.length) ?: return@forEach
        val style = flags(run.weight == "FONT_WEIGHT_BOLD" || run.weight == "FONT_WEIGHT_MEDIUM",
            run.italic == true || run.style == "FONT_STYLE_ITALIC", run.strikethrough == true,
            run.underline == true)
        addRun(spans, range.first, range.last + 1, style, null)
    }
    commandRuns?.filterNotNull()?.forEach { run ->
        val range = range(text, run.startIndex, run.length) ?: return@forEach
        addRun(spans, range.first, range.last + 1, 0, run.onTap?.innertubeCommand)
    }
    return MediaDescription(text, spans)
}

private fun range(text: String, startIndex: Int?, length: Int?): IntRange? {
    val start = startIndex ?: 0
    val count = length ?: return null
    if (start !in text.indices || count <= 0 || count > text.length - start) return null
    val end = start + count
    fun splitsSurrogate(index: Int) = index in 1 until text.length &&
        Character.isSurrogatePair(text[index - 1], text[index])
    return if (splitsSurrogate(start) || splitsSurrogate(end)) null else start until end
}

private fun flags(bold: Boolean, italic: Boolean, strike: Boolean, underline: Boolean) =
    (if (bold) MediaDescription.BOLD else 0) or (if (italic) MediaDescription.ITALIC else 0) or
        (if (strike) MediaDescription.STRIKE else 0) or (if (underline) MediaDescription.UNDERLINE else 0)

private fun addRun(spans: MutableList<MediaDescription.Run>, start: Int, end: Int, style: Int,
                   endpoint: NavigationEndpointItem?) {
    val url = endpoint?.urlEndpoint?.url
    val channel = endpoint?.browseEndpoint?.browseId?.takeIf { it.matches(Regex("UC[A-Za-z0-9_-]{22}")) }
    val watch = endpoint?.watchEndpoint
    val video = watch?.videoId
    val seconds = watch?.startTimeSeconds ?: -1
    if (style != 0 || url != null || channel != null || video != null || seconds >= 0) {
        spans.add(MediaDescription.Run(start, end, style, url, channel, video, seconds))
    }
}
