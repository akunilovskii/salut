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
                        "authorThumbnail":{"thumbnails":[{"url":"//example.org/avatar"}]},
                        "actionButtons":{"commentActionButtonsRenderer":{"replyButton":{"buttonRenderer":{"text":{"simpleText":"42"}}}}},
                        "contentText":{"runs":[{"text":"Hello "},{"text":"world"}]},
                        "backstageAttachment":{"pollRenderer":{"totalVotes":{"simpleText":"99 votes"},"choices":[{"text":{"simpleText":"Yes"}}]}}
                      }},"comments":{"commentsEntryPointHeaderRenderer":{
                        "teaserContent":{"simpleText":"Preview"},
                        "teaserAvatar":{"thumbnails":[{"url":"//example.org/reader"}]}}}}},
                      {"continuationItemRenderer":{"continuationEndpoint":{"continuationCommand":{"token":"more"}}}},
                      {"comments":{"continuationItemRenderer":{"continuationCommand":{"token":"wrong"}}}}
                    ]}}}
                ]}}}
                """).getAsJsonObject();
        var page = ChannelPosts.parse(ChannelProfileParser.at(ChannelPosts.tab(root), "content"));
        assertEquals("https://example.org/avatar", page.posts.get(0).avatar);
        assertEquals("42", page.posts.get(0).comments);
        assertEquals("https://example.org/reader", page.posts.get(0).commentAvatar);
        assertEquals("Preview", page.posts.get(0).comment);
        assertEquals("99 votes", page.posts.get(0).votes);
        assertEquals("Hello world", page.posts.get(0).body);
        assertEquals("Yes", page.posts.get(0).choices.get(0));
        assertEquals("more", page.next);
        ChannelProfileParser.at(root, "contents", "twoColumnBrowseResultsRenderer", "tabs").getAsJsonArray().remove(1);
        assertNull(ChannelPosts.tab(root));
    }

    @Test public void continuationRetainsGalleryAndPlayableAttachment() {
        var page = ChannelPosts.parse(JsonParser.parseString("""
                [{"postRenderer":{"backstageAttachment":{"postMultiImageRenderer":{"images":[
                  {"backstageImageRenderer":{"image":{"thumbnails":[{"url":"https://example.org/image","width":800,"height":400}]}}},
                  {"backstageImageRenderer":{"image":{"thumbnails":[{"url":"//example.org/second"}]}}}
                ]}}}},{"backstagePostRenderer":{"backstageAttachment":{"videoRenderer":{"videoId":"clip"}}}}]
                """));
        assertEquals("https://example.org/image", page.posts.get(0).images.get(0));
        assertEquals(2f, page.posts.get(0).imageRatios.get(0), 0f);
        assertEquals("https://example.org/second", page.posts.get(0).images.get(1));
        assertEquals("clip", page.posts.get(1).videoId);
        assertNull(page.next);
    }
}
