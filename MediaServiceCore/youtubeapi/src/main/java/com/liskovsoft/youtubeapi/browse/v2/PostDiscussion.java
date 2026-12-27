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
    public boolean nextUsesWatch, newestUsesWatch, readOnly;
    public String newestToken;

    // Other continuations in a post detail response can belong to recommendations or an attached video.
    private static JsonElement section(JsonElement node) {
        if (node == null) return null;
        if (node.isJsonArray()) {
            for (JsonElement child : node.getAsJsonArray()) {
                JsonElement result = section(child);
                if (result != null) return result;
            }
        } else if (node.isJsonObject()) {
            for (String key : new String[]{"targetId", "sectionIdentifier", "panelIdentifier"}) {
                String id = string(at(node, key));
                if (id != null && id.contains("comment") && !id.contains("replies")
                        && (find(node, "continuationItemRenderer") != null
                        || find(node, "nextContinuationData") != null)) return node;
            }
            for (Map.Entry<String, JsonElement> entry : node.getAsJsonObject().entrySet()) {
                String key = entry.getKey();
                if (key.equals("videoRenderer") || key.equals("backstagePostRenderer") || key.equals("replies")) continue;
                if (key.equals("comments") || key.equals("commentsSectionRenderer") || key.equals("commentsEntryPointHeaderRenderer")) {
                    if (ChannelClips.token(entry.getValue()) != null
                            || find(entry.getValue(), "nextContinuationData") != null) return entry.getValue();
                }
                JsonElement result = section(entry.getValue());
                if (result != null) return result;
            }
        }
        return null;
    }

    static PostDiscussion publicDetail(String html, String postId) {
        java.util.regex.Matcher start = java.util.regex.Pattern.compile(
                "(?:var\\s+ytInitialData|window\\[.ytInitialData.\\]|ytInitialData)\\s*=\\s*(?=\\{)").matcher(html);
        if (!start.find()) throw new IllegalStateException("Missing initial data");
        com.google.gson.stream.JsonReader reader = new com.google.gson.stream.JsonReader(
                new java.io.StringReader(html.substring(start.end())));
        JsonObject root = com.google.gson.JsonParser.parseReader(reader).getAsJsonObject();
        String actual = string(find(at(root, "contents"), "postId"));
        if (!postId.equals(actual)) throw new IllegalStateException("Different post");
        PostDiscussion page = detail(root);
        if (page.next == null) {
            Set<String> tokens = new HashSet<>();
            browseTokens(root, tokens);
            if (tokens.size() == 1) page.next = tokens.iterator().next();
        }
        return page;
    }

    private static void browseTokens(JsonElement node, Set<String> tokens) {
        if (node.isJsonArray()) {
            for (JsonElement child : node.getAsJsonArray()) browseTokens(child, tokens);
        } else if (node.isJsonObject()) {
            String token = string(at(node, "continuationCommand", "token"));
            if (token != null && "/youtubei/v1/browse".equals(string(at(node, "commandMetadata",
                    "webCommandMetadata", "apiUrl")))) tokens.add(token);
            for (Map.Entry<String, JsonElement> entry : node.getAsJsonObject().entrySet()) {
                browseTokens(entry.getValue(), tokens);
            }
        }
    }

    static PostDiscussion detail(JsonObject root) {
        PostDiscussion page = new PostDiscussion();
        JsonElement comments = section(root);
        JsonElement endpoint = find(comments, "continuationItemRenderer");
        if (endpoint == null) endpoint = comments;
        page.next = ChannelClips.token(endpoint);
        if (page.next == null) page.next = string(at(find(comments, "nextContinuationData"), "continuation"));
        page.nextUsesWatch = watchContinuation(endpoint);
        page.header(root);
        return page;
    }

    public static String countLabel(String label) {
        if (label == null) return null;
        java.util.regex.Matcher match = java.util.regex.Pattern.compile(
                "(?iu)\\d+(?:[.,\\p{Zs}]\\d+)*(?:[\\p{Zs}]*(?:тыс\\.?|млн|млрд|[kmb])(?!\\p{L}))?").matcher(label);
        return match.find() ? match.group() : null;
    }

    // Generic "params" is meaningful only inside the corresponding write command.
    private static String writeParams(JsonElement node, boolean reply) {
        String key = reply ? "createReplyParams" : "createCommentParams";
        String value = params(node, key);
        if (reply && value == null) value = params(node, "createCommentReplyParams");
        if (value == null) {
            JsonElement command = find(node, reply ? "createCommentReplyEndpoint" : "createCommentEndpoint");
            value = string(at(command, "params"));
        }
        return value == null || value.trim().isEmpty() ? null : value;
    }

    private void header(JsonObject root) {
        createParams = writeParams(root, false);
        JsonElement header = find(root, "commentsHeaderRenderer");
        count = text(at(header, "countText"));
        if (count == null) count = text(find(root, "commentsCount"));
        JsonElement sorts = at(find(root, "sortFilterSubMenuRenderer"), "subMenuItems");
        if (sorts != null && sorts.isJsonArray() && sorts.getAsJsonArray().size() > 1) {
            JsonElement newest = sorts.getAsJsonArray().get(1);
            newestToken = ChannelClips.token(newest);
            newestUsesWatch = watchContinuation(newest);
        }
    }

    public void restrictToReading() {
        readOnly = true;
        createParams = null;
        for (Row row : rows) row.replyParams = null;
    }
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
            JsonElement payload = at(m, "payload");
            if (key != null) page.entities.put(key, payload);
            String commentKey = string(at(payload, "commentEntityPayload", "key"));
            if (commentKey != null) page.entities.put(commentKey, payload);
        }
        page.header(root);
        JsonElement actions = at(root, "onResponseReceivedEndpoints");
        if (actions == null) actions = at(root, "onResponseReceivedActions");
        if (actions == null) actions = at(root, "continuationContents");
        if (actions == null) actions = at(root, "onResponseReceivedCommands");
        if (actions == null) actions = at(root, "contents");
        if (actions == null) throw new IllegalStateException("Missing post discussion");
        page.walk(actions);
        if (page.rows.isEmpty() && (find(actions, "commentViewModel") != null
                || find(actions, "commentThreadRenderer") != null || find(actions, "messageRenderer") == null
                && find(actions, "commentsHeaderRenderer") == null && page.next == null)) {
            throw new IllegalStateException("Missing comment rows");
        }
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
                    case "commentThreadRenderer": case "commentThreadViewModel": add(item); break;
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
        if (post == null) post = find(model, "commentEntityPayload");
        if (legacy != null) {
            row.id = string(at(legacy, "commentId"));
            row.message = text(at(legacy, "contentText"));
            row.author = text(at(legacy, "authorText"));
            row.avatar = image(at(legacy, "authorThumbnail"));
            row.published = text(at(legacy, "publishedTimeText"));
        } else {
            row.id = params(model, "commentId");
            if (row.id == null) row.id = string(at(post, "properties", "commentId"));
            row.message = text(at(post, "properties", "content"));
            if (row.message == null) row.message = text(at(model, "contentText"));
            row.author = text(at(post, "author", "displayName"));
            if (row.author == null) row.author = text(at(model, "authorText"));
            row.avatar = string(at(post, "author", "avatarThumbnailUrl"));
            row.published = text(at(post, "properties", "publishedTime"));
            row.replyCount = text(at(post, "toolbar", "replyCount"));
        }
        row.replyParams = writeParams(legacy != null ? legacy : model, true);
        if (row.replyParams == null) row.replyParams = writeParams(entities.get(params(model, "toolbarSurfaceKey")), true);
        if (row.replyParams == null) row.replyParams = writeParams(entity, true);
        JsonElement replies = at(item, "replies");
        if (replies == null) replies = find(item, "commentRepliesRenderer");
        row.replies = ChannelClips.token(replies);
        row.repliesUseWatch = watchContinuation(replies);
        if (row.replies == null) row.replies = string(at(find(replies, "nextContinuationData"), "continuation"));
        if (row.replyCount == null) row.replyCount = text(find(replies, "moreText"));
        if (row.message != null) rows.add(row);
    }
}
