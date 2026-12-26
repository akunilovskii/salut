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
        public final List<String> images = new ArrayList<>();
        public final List<String> choices = new ArrayList<>();

        Post(JsonElement post) {
            author = text(at(post, "authorText"));
            avatar = image(at(post, "authorThumbnail"));
            date = text(at(post, "publishedTimeText"));
            body = text(at(post, "contentText"));
            likes = text(at(post, "voteCount"));
            comments = text(find(at(post, "actionButtons"), "replyButtonText"));
            JsonElement media = at(post, "backstageAttachment");
            JsonElement video = at(media, "videoRenderer");
            videoId = string(at(video, "videoId"));
            videoTitle = text(at(video, "title"));
            preview = image(at(video, "thumbnail"));
            addImage(at(media, "backstageImageRenderer"));
            JsonElement gallery = at(media, "postMultiImageRenderer", "images");
            if (gallery != null && gallery.isJsonArray())
                for (JsonElement item : gallery.getAsJsonArray()) addImage(item);
            JsonElement options = at(media, "pollRenderer", "choices");
            if (options != null && options.isJsonArray())
                for (JsonElement option : options.getAsJsonArray()) {
                    String label = text(at(option, "text"));
                    if (label != null) choices.add(label);
                }
        }

        private void addImage(JsonElement item) {
            String url = image(item);
            if (url != null) images.add(url);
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
                    case "backstagePostRenderer":
                    case "postRenderer":
                        posts.add(new Post(entry.getValue()));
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
