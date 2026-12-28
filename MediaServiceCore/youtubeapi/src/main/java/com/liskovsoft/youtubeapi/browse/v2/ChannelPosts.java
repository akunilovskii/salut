package com.liskovsoft.youtubeapi.browse.v2;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import static com.liskovsoft.youtubeapi.browse.v2.ChannelProfileParser.*;

public final class ChannelPosts {
    public final List<Post> posts = new ArrayList<>();
    public String next;

    public static final class Post {
        public final String author, avatar, date, body, likes, comments, videoId, videoTitle, preview;
        public final String id, authorId, votes, comment, commentAvatar;
        public final List<Float> imageRatios = new ArrayList<>();
        public final List<String> images = new ArrayList<>();
        String feedChannel, tabParams;
        public final boolean commentsClosed;
        public final PostPoll poll;
        public final List<String> choices;

        Post(JsonElement post, JsonElement discussion) {
            id = string(at(post, "postId"));
            authorId = string(at(post, "authorEndpoint", "browseEndpoint", "browseId"));
            author = text(at(post, "authorText"));
            avatar = image(at(post, "authorThumbnail"));
            date = text(at(post, "publishedTimeText"));
            body = text(at(post, "contentText"));
            likes = text(at(post, "voteCount"));
            JsonElement actions = at(post, "actionButtons");
            JsonElement reply = find(actions, "replyButton");
            commentsClosed = PostDiscussion.closed(post) || PostDiscussion.closed(discussion)
                    || PostDiscussion.disabledButton(reply);
            comments = count(find(actions, "replyButtonText"), find(reply, "text"),
                    find(discussion, "commentCount"), find(discussion, "commentsCount"), find(discussion, "countText"),
                    at(post, "commentCount"), find(reply, "title"));
            JsonElement sample = find(discussion, "commentRenderer");
            if (sample == null) sample = find(discussion, "commentTeaserRenderer");
            String content = text(at(sample, "contentText"));
            comment = content != null ? content : text(find(discussion, "teaserContent"));
            String photo = image(at(sample, "authorThumbnail"));
            commentAvatar = photo != null ? photo : image(find(discussion, "teaserAvatar"));
            JsonElement media = at(post, "backstageAttachment");
            JsonElement video = at(media, "videoRenderer");
            videoId = string(at(video, "videoId"));
            videoTitle = text(at(video, "title"));
            preview = image(at(video, "thumbnail"));
            addImage(at(media, "backstageImageRenderer"));
            JsonElement gallery = at(media, "postMultiImageRenderer", "images");
            if (gallery != null && gallery.isJsonArray())
                for (JsonElement item : gallery.getAsJsonArray()) addImage(item);
            poll = new PostPoll(at(media, "pollRenderer"));
            votes = poll.total;
            choices = poll.labels;
        }

        private static String count(JsonElement... candidates) {
            for (JsonElement value : candidates) {
                String label = value != null && value.isJsonPrimitive() ? value.getAsString() : text(value);
                if (label != null && label.matches(".*[0-9].*")) return label;
            }
            return null;
        }

        private void addImage(JsonElement item) {
            String url = image(item);
            if (url == null) return;
            images.add(url);
            float ratio = 1f;
            JsonElement sizes = find(item, "thumbnails");
            if (sizes != null && sizes.isJsonArray()) {
                for (JsonElement size : sizes.getAsJsonArray()) {
                    JsonElement w = at(size, "width"), h = at(size, "height");
                    if (w != null && h != null && w.isJsonPrimitive() && h.isJsonPrimitive()
                            && w.getAsJsonPrimitive().isNumber() && h.getAsJsonPrimitive().isNumber()
                            && w.getAsFloat() > 0 && h.getAsFloat() > 0)
                        ratio = w.getAsFloat() / h.getAsFloat();
                }
            }
            imageRatios.add(ratio);
        }
    }

    static JsonElement tab(JsonObject root) {
        JsonElement tabs = find(at(root, "contents"), "tabs");
        if (tabs == null || !tabs.isJsonArray()) throw new IllegalStateException("Missing channel tabs");
        for (JsonElement item : tabs.getAsJsonArray()) {
            JsonElement tab = at(item, "tabRenderer");
            String url = string(at(tab, "endpoint", "commandMetadata", "webCommandMetadata", "url"));
            if (url != null && url.matches(".*/(posts|community)/?([?#].*)?")) return tab;
        }
        return null;
    }

    static ChannelPosts webPage(JsonObject root, boolean continuation, String channel, String params) {
        JsonElement content = continuation ? find(root, "continuationItems") : at(tab(root), "content");
        if (continuation && content == null) content = at(root, "continuationContents");
        ChannelPosts page = parse(content);
        // Only the first page can be addressed by channel and tab parameters alone.
        if (!continuation) for (Post post : page.posts) {
            post.feedChannel = channel;
            post.tabParams = params;
        }
        return page;
    }

    // Restrict action discovery to one thread. Never take a neighbouring poll or its discussion.
    static JsonObject actionThread(JsonElement node, String id) {
        if (node == null) return null;
        if (node.isJsonArray()) {
            for (JsonElement child : node.getAsJsonArray()) {
                JsonObject match = actionThread(child, id);
                if (match != null) return match;
            }
        } else if (node.isJsonObject()) {
            for (Map.Entry<String, JsonElement> entry : node.getAsJsonObject().entrySet()) {
                String key = entry.getKey();
                JsonElement value = entry.getValue();
                if (key.equals("backstagePostThreadRenderer") || key.equals("postThreadRenderer")) {
                    if (id.equals(string(at(value, "post", "backstagePostRenderer", "postId")))
                            || id.equals(string(at(value, "post", "postRenderer", "postId"))))
                        return node.getAsJsonObject();
                } else if (key.equals("backstagePostRenderer") || key.equals("postRenderer")) {
                    if (id.equals(string(at(value, "postId")))) return node.getAsJsonObject();
                } else if (!key.equals("comments") && !key.equals("replies")) {
                    JsonObject match = actionThread(value, id);
                    if (match != null) return match;
                }
            }
        }
        return null;
    }

    static ChannelPosts parse(JsonElement content) {
        if (content == null) throw new IllegalStateException("Missing posts content");
        ChannelPosts page = new ChannelPosts();
        page.collect(content);
        return page;
    }

    private void collect(JsonElement node) {
        if (node.isJsonArray()) {
            for (JsonElement child : node.getAsJsonArray()) collect(child);
        } else if (node.isJsonObject()) {
            for (Map.Entry<String, JsonElement> entry : node.getAsJsonObject().entrySet()) {
                switch (entry.getKey()) {
                    case "backstagePostThreadRenderer":
                    case "postThreadRenderer":
                        JsonElement thread = entry.getValue();
                        JsonElement post = at(thread, "post", "backstagePostRenderer");
                        if (post == null) post = at(thread, "post", "postRenderer");
                        if (post != null) posts.add(new Post(post, at(thread, "comments")));
                        else collect(thread);
                        break;
                    case "backstagePostRenderer":
                    case "postRenderer":
                        posts.add(new Post(entry.getValue(), null));
                        break;
                    case "nextContinuationData":
                        next = string(at(entry.getValue(), "continuation"));
                        break;
                    case "continuationItemRenderer":
                        next = string(at(find(entry.getValue(), "continuationCommand"), "token"));
                        break;
                    case "comments":
                    case "replies":
                        break;
                    default:
                        collect(entry.getValue());
                }
            }
        }
    }
}
