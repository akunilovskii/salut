package com.liskovsoft.youtubeapi.browse.v2

import com.liskovsoft.youtubeapi.comments.CommentsApiParams.Proto
import java.net.URLEncoder

/** Only constructed from a verified discussion belonging to the displayed post. */
class PostCommentWrite private constructor(
    internal val owner: String,
    internal val params: String,
    private val rootId: String?
) {
    val reply get() = rootId != null

    // A create returns its own actionResult. Other renderers in the response may be existing comments.
    internal fun confirmed(answer: com.google.gson.JsonObject): Boolean {
        if (answer.has("error")) return false
        val result = answer.get("actionResult")
        return ChannelProfileParser.string(ChannelProfileParser.at(result, "status")) == "STATUS_SUCCEEDED"
    }

    internal fun belongsToBranch(id: String) = rootId != null && id.startsWith("$rootId.") && id.length > rootId.length + 1

    companion object {
        private val postId = Regex("Ug[A-Za-z0-9_-]{10,80}")
        private val channelId = Regex("UC[A-Za-z0-9_-]{22}")
        private val commentId = Regex("Ug[A-Za-z0-9_-]{10,80}")

        @JvmStatic fun forTarget(post: ChannelPosts.Post, page: PostDiscussion, row: PostDiscussion.Row?,
                                 owner: String, current: String, signed: Boolean): PostCommentWrite? {
            if (!signed || owner.isBlank() || owner == "anonymous" || owner != current ||
                post.id == null || post.id != page.postId || !postId.matches(post.id) ||
                post.authorId == null || !channelId.matches(post.authorId) ||
                post.commentsClosed || page.closed) return null
            val root = row?.root()
            if (root != null && (root.id == null || !commentId.matches(root.id) ||
                    root.replyClosed || row.replyClosed || root.discussionId != post.id)) return null
            val supplied = if (root == null) page.createParams else root.replyParams
            val params = if (!page.readOnly && !supplied.isNullOrBlank()) supplied
                         else encode(post.id, post.authorId, root?.id)
            return PostCommentWrite(owner, params, root?.id)
        }

        private fun encode(post: String, author: String, root: String?): String {
            val data = Proto()
            if (root != null) data.string(4, root)
            data.message(5, Proto().varint(1, 0)).varint(10, 1).string(20, post).string(21, author)
            if (root != null) {
                data.varint(27, 0).varint(29, 0).message(43, Proto()).message(44, Proto())
            }
            data.varint(45, 1).varint(53, 0)
            return URLEncoder.encode(data.bytes.readByteString().base64(), "UTF-8")
        }
    }
}
