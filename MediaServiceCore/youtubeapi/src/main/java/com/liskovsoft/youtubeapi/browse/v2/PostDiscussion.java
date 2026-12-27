package com.liskovsoft.youtubeapi.browse.v2;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.*;
import static com.liskovsoft.youtubeapi.browse.v2.ChannelProfileParser.*;

/** Parameters belong to a post or thread. Never substitute an attached video's identifier. */
public final class PostDiscussion {
    public static final class Row {
        public String id, author, avatar, message, replies, replyParams, published, replyCount;
        public boolean repliesUseWatch;
    }

    public final List<Row> rows = new ArrayList<>();
    public String next, createParams, count;
    public boolean nextUsesWatch;
    private final Map<String, JsonElement> entities = new HashMap<>();

    private static String params(JsonElement value, String key) {
        JsonElement data = find(value, key);
        return data == null ? null : string(data);
    }

    public static PostDiscussion parse(JsonObject root) {
        PostDiscussion page = new PostDiscussion();
        JsonElement mutations = find(at(root, "frameworkUpdates"), "mutations");
        if (mutations != null && mutations.isJsonArray()) for (JsonElement m : mutations.getAsJsonArray()) {
            String key = string(at(m, "entityKey"));
            if (key != null) page.entities.put(key, at(m, "payload"));
        }
        page.createParams = params(root, "createCommentParams");
        page.count = text(at(find(root, "commentsHeaderRenderer"), "countText"));
        JsonElement actions = at(root, "onResponseReceivedEndpoints");
        if (actions == null) actions = at(root, "onResponseReceivedActions");
        if (actions == null) actions = at(root, "continuationContents");
        if (actions == null) throw new IllegalStateException("Missing post discussion");
        page.walk(actions);
        page.entities.clear();
        return page;
    }

    private static boolean watchContinuation(JsonElement node) {
        return "CONTINUATION_REQUEST_TYPE_WATCH_NEXT".equals(string(at(find(node, "continuationCommand"), "request")))
                || "/youtubei/v1/next".equals(string(at(find(node, "webCommandMetadata"), "apiUrl")));
    }

    private void walk(JsonElement node) {
        if (node == null) return;
        if (node.isJsonArray()) {
            for (JsonElement child : node.getAsJsonArray()) walk(child);
        } else if (node.isJsonObject()) {
            for (Map.Entry<String, JsonElement> child : node.getAsJsonObject().entrySet()) {
                JsonElement item = child.getValue();
                switch (child.getKey()) {
                    case "commentThreadRenderer": add(item); break;
                    case "commentRenderer": case "commentViewModel": add(node); return;
                    case "continuationItemRenderer":
                        next = ChannelClips.token(item);
                        nextUsesWatch = watchContinuation(item);
                        break;
                    case "nextContinuationData": next = string(at(item, "continuation")); break;
                    case "commentsHeaderRenderer": case "header": case "menu": break;
                    default: walk(item);
                }
            }
        }
    }

    private void add(JsonElement item) {
        Row row = new Row();
        JsonElement legacy = find(item, "commentRenderer");
        JsonElement model = find(item, "commentViewModel");
        JsonElement entity = entities.get(params(model, "commentKey"));
        JsonElement post = find(entity, "commentEntityPayload");
        if (legacy != null) {
            row.id = string(at(legacy, "commentId"));
            row.message = text(at(legacy, "contentText"));
            row.author = text(at(legacy, "authorText"));
            row.avatar = image(at(legacy, "authorThumbnail"));
            row.published = text(at(legacy, "publishedTimeText"));
        } else {
            row.id = params(model, "commentId");
            row.message = text(at(post, "properties", "content"));
            row.author = text(at(post, "author", "displayName"));
            row.avatar = string(at(post, "author", "avatarThumbnailUrl"));
            row.published = text(at(post, "properties", "publishedTime"));
            row.replyCount = text(at(post, "toolbar", "replyCount"));
        }
        row.replyParams = params(item, "createReplyParams");
        if (row.replyParams == null) row.replyParams = params(entities.get(params(model, "toolbarSurfaceKey")), "createReplyParams");
        JsonElement replies = at(item, "replies");
        row.replies = ChannelClips.token(replies);
        row.repliesUseWatch = watchContinuation(replies);
        if (row.replies == null) row.replies = string(at(find(replies, "nextContinuationData"), "continuation"));
        if (row.replyCount == null) row.replyCount = text(find(replies, "moreText"));
        if (row.message != null) rows.add(row);
    }
}
