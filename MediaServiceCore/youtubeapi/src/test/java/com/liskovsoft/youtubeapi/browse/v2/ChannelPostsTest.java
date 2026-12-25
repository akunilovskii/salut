package com.liskovsoft.youtubeapi.browse.v2;

import com.google.gson.JsonParser;
import org.junit.Test;
import static org.junit.Assert.*;

public class ChannelPostsTest {
    @Test public void discoversByEndpointAndKeepsFeedCursorSeparateFromComments() {
        var root = JsonParser.parseString("""
                {"contents":{"twoColumnBrowseResultsRenderer":{"tabs":[
                  {"tabRenderer":{"endpoint":{"commandMetadata":{"webCommandMetadata":{"url":"/@test/videos"}}}}},
                  {"tabRenderer":{"endpoint":{"commandMetadata":{"webCommandMetadata":{"url":"/@test/posts"}}},
                    "content":{"contents":[
                      {"backstagePostThreadRenderer":{"post":{"backstagePostRenderer":{
                        "contentText":{"runs":[{"text":"Hello "},{"text":"world"}]},
                        "backstageAttachment":{"pollRenderer":{"choices":[{"text":{"simpleText":"Yes"}}]}}
                      }}}},
                      {"continuationItemRenderer":{"continuationEndpoint":{"continuationCommand":{"token":"more"}}}},
                      {"comments":{"continuationItemRenderer":{"continuationCommand":{"token":"wrong"}}}}
                    ]}}}
                ]}}}
                """).getAsJsonObject();
        var page = ChannelPosts.parse(ChannelProfileParser.at(ChannelPosts.tab(root), "content"));
        assertEquals("Hello world", page.posts.get(0).body);
        assertEquals("Yes", page.posts.get(0).choices.get(0));
        assertEquals("more", page.next);
        ChannelProfileParser.at(root, "contents", "twoColumnBrowseResultsRenderer", "tabs").getAsJsonArray().remove(1);
        assertNull(ChannelPosts.tab(root));
    }

    @Test public void continuationRetainsGalleryAndPlayableAttachment() {
        var page = ChannelPosts.parse(JsonParser.parseString("""
                [{"postRenderer":{"backstageAttachment":{"postMultiImageRenderer":{"images":[
                  {"backstageImageRenderer":{"image":{"thumbnails":[{"url":"https://example.org/image"}]}}}
                ]}}}},{"backstagePostRenderer":{"backstageAttachment":{"videoRenderer":{"videoId":"clip"}}}}]
                """));
        assertEquals("https://example.org/image", page.posts.get(0).images.get(0));
        assertEquals("clip", page.posts.get(1).videoId);
        assertNull(page.next);
    }
}
