package com.liskovsoft.youtubeapi.browse.v2;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.*;
import static com.liskovsoft.youtubeapi.browse.v2.ChannelProfileParser.*;

/** Parameters belong to a post or thread. Never substitute an attached video's identifier. */
public final class PostDiscussion {
    public static final class Row {
        public String id, author, avatar, message, replies, replyParams, published, replyCount;
        public boolean repliesUseWatch, creatorPreview, expanded, loading, failed, child;
        Row parent;
        String discussionId;
        boolean replyClosed;
        public final Footer footer = new Footer(this);
        public final List<Row> children = new ArrayList<>();

        public Row root() { return parent == null ? this : parent; }

        public boolean hasReplies() { return replies != null || !children.isEmpty(); }

        public void showPostedReply(Row reply) {
            for (Row existing : children) if (reply.id.equals(existing.id)) return;
            reply.parent = this;
            reply.child = true;
            children.add(0, reply);
            expanded = true;
            replyCount = null;
        }

        public void appendReplies(PostDiscussion page) {
            replyClosed |= page.closed;
            Set<String> seen = new HashSet<>();
            for (Row old : children) if (old.id != null) seen.add(old.id);
            for (Row reply : page.rows) {
                if (reply.id != null && !seen.add(reply.id)) continue;
                reply.child = true;
                reply.parent = this;
                children.add(reply);
            }
            replies = Objects.equals(replies, page.next) ? null : page.next;
            repliesUseWatch = page.nextUsesWatch;
            loading = failed = false;
        }

        public void restrictToReading() {
            replyParams = null;
            for (Row child : children) child.restrictToReading();
        }
    }

    public static final class Footer {
        public final Row parent;
        private Footer(Row parent) { this.parent = parent; }
    }

    /** One list per sort order, using stable row and footer identities. */
    public static final class Threads {
        public final List<Row> roots = new ArrayList<>();
        private final Set<String> rootIds = new HashSet<>();
        public final List<Object> visible = new ArrayList<>();

        public Row append(PostDiscussion page, boolean first) {
            Row auto = null;
            for (Row row : page.rows) {
                if (row.id != null && !rootIds.add(row.id)) continue;
                roots.add(row);
                visible.add(row);
                if (first && auto == null && row.creatorPreview && row.children.isEmpty() && row.replies != null) {
                    auto = row;
                    row.expanded = true;
                }
                insertChildren(row, visible.size());
            }
            return auto;
        }

        private void insertChildren(Row row, int start) {
            if (!row.expanded) return;
            visible.addAll(start, row.children);
            if (row.replies != null) visible.add(start + row.children.size(), row.footer);
        }

        public void refresh(Row row) {
            int index = visible.indexOf(row);
            if (index < 0) return;
            int end = index + 1;
            while (end < visible.size()) {
                Object item = visible.get(end);
                if (item instanceof Row && !((Row) item).child) break;
                end++;
            }
            visible.subList(index + 1, end).clear();
            insertChildren(row, index + 1);
        }

        public void clear() {
            rootIds.clear();
            roots.clear();
            visible.clear();
        }
    }

    public final List<Row> rows = new ArrayList<>();
    public String next, createParams, count;
    public boolean nextUsesWatch, newestUsesWatch, readOnly;
    public String newestToken;
    String postId;
    boolean closed;

    public boolean isClosed() { return closed; }
    public void closeWrites() { closed = true; }

    void bindPost(String id) {
        postId = id;
        for (Row row : rows) row.discussionId = id;
    }

    private static boolean flag(JsonElement node, String key, boolean expected) {
        JsonElement value = at(node, key);
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isBoolean()
                && value.getAsBoolean() == expected;
    }

    static boolean closed(JsonElement node) {
        return flag(node, "canCreateComment", false) || flag(node, "commentsDisabled", true) || flag(node, "isCommentsDisabled", true)
                || flag(node, "commentsClosed", true) || flag(node, "isCommentingDisabled", true)
                || flag(node, "commentsEnabled", false) || flag(node, "isCommentingEnabled", false)
                || flag(node, "canComment", false) || flag(node, "allowComments", false)
                || at(node, "commentsDisabledMessageRenderer") != null;
    }

    static boolean disabledButton(JsonElement button) {
        return flag(button, "isDisabled", true) || flag(button, "disabled", true)
                || flag(at(button, "buttonRenderer"), "isDisabled", true);
    }

    private static boolean replyClosed(JsonElement node) {
        return flag(node, "canReply", false) || flag(node, "isReplyDisabled", true) || flag(node, "canCreateReply", false)
                || flag(node, "repliesDisabled", true) || disabledButton(find(node, "replyButton"));
    }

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
        page.closed |= closed(comments) || closed(find(root, "backstagePostRenderer"))
                || closed(find(root, "postRenderer"));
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
        closed = closed(root) || closed(header) || closed(at(header, "createRenderer", "commentSimpleboxRenderer")) || find(root, "commentsDisabledMessageRenderer") != null
                || disabledButton(at(header, "createRenderer", "commentSimpleboxRenderer"));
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
        for (Row row : rows) row.restrictToReading();
    }
    private final Map<String, JsonElement> entities;

    public PostDiscussion() { this(new HashMap<>()); }
    private PostDiscussion(Map<String, JsonElement> entities) { this.entities = entities; }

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
        if (page.rows.isEmpty() && page.next == null && find(actions, "messageRenderer") != null
                && find(actions, "commentsHeaderRenderer") == null) page.closed = true;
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
        // A nested preview may use a different renderer from its parent.
        JsonElement comment = at(item, "comment");
        if (comment == null) comment = item;
        JsonElement legacy = at(comment, "commentRenderer");
        JsonElement model = at(comment, "commentViewModel");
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
        }
        JsonElement replyCount = legacy == null ? at(post, "toolbar", "replyCount") : at(legacy, "replyCount");
        row.replyCount = replyCount != null && replyCount.isJsonPrimitive() && replyCount.getAsJsonPrimitive().isNumber()
                ? replyCount.getAsString() : text(replyCount);
        row.replyClosed = flag(item, "canReply", false) || replyClosed(legacy) || replyClosed(model) || replyClosed(at(model, "commentViewModel"))
                || replyClosed(at(post, "properties")) || replyClosed(at(post, "toolbar"))
                || replyClosed(at(entities.get(params(model, "toolbarSurfaceKey")), "commentToolbarSurfaceEntityPayload"));
        row.replyParams = writeParams(legacy != null ? legacy : model, true);
        if (row.replyParams == null) row.replyParams = writeParams(entities.get(params(model, "toolbarSurfaceKey")), true);
        if (row.replyParams == null) row.replyParams = writeParams(entity, true);
        JsonElement replies = at(item, "replies");
        if (replies == null) replies = find(item, "commentRepliesRenderer");
        JsonElement renderer = at(replies, "commentRepliesRenderer");
        if (renderer == null) renderer = replies;
        row.replyClosed |= flag(renderer, "canReply", false) || flag(renderer, "repliesDisabled", true);
        row.creatorPreview = at(renderer, "viewRepliesCreatorThumbnail") != null;
        if (renderer == null) {
            if (row.message != null) rows.add(row);
            return;
        }
        PostDiscussion nested = new PostDiscussion(entities);
        nested.walk(at(renderer, "contents"));
        nested.walk(at(renderer, "continuations"));
        row.appendReplies(nested);
        row.expanded = !row.children.isEmpty();
        if (row.replies == null) {
            // Contents have already been parsed. Never borrow a preview child's cursor.
            if (renderer.isJsonObject()) {
                JsonObject controls = new JsonObject();
                for (Map.Entry<String, JsonElement> field : renderer.getAsJsonObject().entrySet()) {
                    if (!field.getKey().equals("contents") && !field.getKey().equals("continuations"))
                        controls.add(field.getKey(), field.getValue());
                }
                row.replies = ChannelClips.token(controls);
                row.repliesUseWatch = watchContinuation(controls);
                if (row.replies == null) row.replies = string(at(find(controls, "nextContinuationData"), "continuation"));
            }
        }
        if (row.replyCount == null) row.replyCount = text(find(replies, "moreText"));
        if (row.message != null) rows.add(row);
    }
}
