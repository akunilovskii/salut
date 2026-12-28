package com.liskovsoft.youtubeapi.browse.v2;

import com.google.gson.JsonParser;
import org.junit.Test;
import static org.junit.Assert.*;

public class ChannelPostsTest {
    @Test public void previewErrorsOnlyReportKnownProtocolEnums() {
        assertEquals("status=INVALID_ARGUMENT reason=badRequest", PostReadError.describe("""
                {"error":{"status":"INVALID_ARGUMENT","message":"private","errors":[{"reason":"badRequest"}]}}
                """));
        assertEquals("status=UNKNOWN reason=UNKNOWN", PostReadError.describe("""
                {"error":{"status":"private","details":[{"reason":"private"}]}}
                """));
        assertEquals("status=UNKNOWN reason=UNKNOWN", PostReadError.describe("not JSON"));
    }

    @Test public void discoversByEndpointAndKeepsFeedCursorSeparateFromComments() {
        var root = JsonParser.parseString("""
                {"contents":{"twoColumnBrowseResultsRenderer":{"tabs":[
                  {"tabRenderer":{"endpoint":{"commandMetadata":{"webCommandMetadata":{"url":"/@test/videos"}}}}},
                  {"tabRenderer":{"endpoint":{"commandMetadata":{"webCommandMetadata":{"url":"/@test/posts"}}},
                    "content":{"contents":[
                      {"backstagePostThreadRenderer":{"post":{"backstagePostRenderer":{"postId":"poll",
                        "authorThumbnail":{"thumbnails":[{"url":"//example.org/avatar"}]},
                        "actionButtons":{"commentActionButtonsRenderer":{"replyButton":{"buttonRenderer":{"text":{"simpleText":"42"}}}}},
                        "contentText":{"runs":[{"text":"Hello "},{"text":"world"}]},
                        "backstageAttachment":{"pollRenderer":{"totalVotes":{"simpleText":"99 votes"},"choices":[{"text":{"simpleText":"Yes"}}]}}
                      }},"comments":{"commentsEntryPointHeaderRenderer":{
                        "teaserContent":{"simpleText":"Preview"},
                        "teaserAvatar":{"thumbnails":[{"url":"//example.org/reader"}]}}}}},
                      {"postRenderer":{"postId":"photo","contentText":{"simpleText":"Photo"}}},
                      {"continuationItemRenderer":{"continuationEndpoint":{"continuationCommand":{"token":"more"}}}},
                      {"comments":{"continuationItemRenderer":{"continuationCommand":{"token":"wrong"}}}}
                    ]}}}
                ]}}}
                """).getAsJsonObject();
        var page = ChannelPosts.webPage(root, false, "channel", "params");
        assertEquals(2, page.posts.size());
        assertEquals("poll", page.posts.get(0).id);
        assertEquals("photo", page.posts.get(1).id);
        assertEquals("params", page.posts.get(0).tabParams);
        var account = JsonParser.parseString("""
                {"contents":[{"postThreadRenderer":{"post":{"postRenderer":{"postId":"photo"}},
                    "comments":{"nextContinuationData":{"continuation":"photo-only"}}}}]}
                """);
        assertNull(ChannelPosts.actionThread(account, "poll"));
        assertEquals("photo-only", PostDiscussion.detail(ChannelPosts.actionThread(account, "photo")).next);
        var more = ChannelPosts.webPage(JsonParser.parseString("""
                {"onResponseReceivedEndpoints":[{"appendContinuationItemsAction":{"continuationItems":[
                    {"postRenderer":{"postId":"later"}},{"continuationItemRenderer":{"continuationCommand":{"token":"last"}}}
                ]}}]}
                """).getAsJsonObject(), true, "channel", "params");
        assertEquals("later", more.posts.get(0).id);
        assertNull(more.posts.get(0).tabParams);
        assertEquals("last", more.next);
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

    @Test public void shortsUseServerOrderKeysAndIgnoreFallbackVideos() {
        var root = JsonParser.parseString("""
            {"contents":{"tabs":[
              {"tabRenderer":{"endpoint":{"commandMetadata":{"webCommandMetadata":{"url":"/@a/videos"}}},
                "content":{"videoRenderer":{"videoId":"wrong"}}}},
              {"tabRenderer":{"endpoint":{"commandMetadata":{"webCommandMetadata":{"url":"/@a/shorts"}}},
                "content":{"richGridRenderer":{"header":{"feedFilterChipBarRenderer":{"contents":[
                  {"chipCloudChipRenderer":{"text":"Latest"}},
                  {"chipCloudChipRenderer":{"text":"Popular","navigationEndpoint":{"continuationCommand":{"token":"popular"}}}},
                  {"chipCloudChipRenderer":{"text":"Oldest","navigationEndpoint":{"continuationCommand":{"token":"old"}}}}
                ]}},"contents":[{"shortsLockupViewModel":{"onTap":{"reelWatchEndpoint":{"videoId":"short","thumbnail":{"thumbnails":[{"url":"https://example.org/cover"}]}}},
                  "overlayMetadata":{"primaryText":{"content":"Clip"},"secondaryText":{"content":"53 views"}}}},
                  {"shortsLockupViewModel":{"contentId":"ru","accessibilityText":"Тема ролика, 12,3 тыс. просмотров - смотреть"}},
                  {"continuationItemRenderer":{"continuationCommand":{"token":"page"}}}]}}}}
            ]}}
            """);
        var page = ChannelClips.parse(root, true, false, false);
        assertArrayEquals(new String[]{null, "popular", "old"}, page.sorts);
        assertEquals(2, page.clips.size());
        assertEquals("12,3 тыс. просмотров", page.clips.get(1).views);
        assertEquals("short", page.clips.get(0).id);
        assertEquals("https://example.org/cover", page.clips.get(0).thumbnail);
        assertEquals("53 views", page.clips.get(0).views);
        assertEquals("page", page.next);
        assertTrue(ChannelClips.parse(root, false, false, false).clips.isEmpty());
    }

    @Test public void scheduledBroadcastDependsOnChannelFilterAndKeepsArchive() {
        var data = JsonParser.parseString("""
            {"continuationItems":[
              {"videoRenderer":{"videoId":"premiere","upcomingEventData":{"startTime":"1900000000"}}},
              {"lockupViewModel":{"contentId":"scheduled","metadata":{"metadataParts":[{"text":{"content":"Запланировано на завтра"}}]}}},
              {"videoRenderer":{"videoId":"archive","lengthText":{"simpleText":"17:03"}}}]}
            """);
        var all = ChannelClips.parse(data, false, true, false);
        assertEquals(3, all.clips.size());
        assertTrue(all.clips.get(1).upcoming);
        assertTrue(all.clips.get(0).upcoming);
        assertEquals(1900000000000L, all.clips.get(0).scheduled);
        var filtered = ChannelClips.parse(data, false, true, true);
        assertEquals(1, filtered.clips.size());
        assertEquals("archive", filtered.clips.get(0).id);
    }

    @Test public void pollUsesOnlyReportedResultsAndExplicitSelection() {
        var publicPoll = new PostPoll(JsonParser.parseString("""
            {"totalVotes":{"simpleText":"97 votes"},"choices":[
              {"text":{"runs":[{"text":"One"}]},"selectServiceEndpoint":{"signInEndpoint":{}}},
              {"text":"Two","votePercentageIfSelected":"61%","votePercentageIfNotSelected":"60%"}]}
            """));
        assertEquals("97 votes", publicPoll.total);
        assertEquals(-1, publicPoll.selected);
        assertEquals(0, publicPoll.reported);
        assertNull(publicPoll.results.get(1));
        assertNull(publicPoll.percentages.get(1));
        var partial = new PostPoll(JsonParser.parseString("""
            {"choices":[{"text":"One","votePercentage":{"simpleText":"39%"},"voteCountText":{"runs":[{"text":"38 votes"}]}},
              {"text":"Two","isSelected":true,"votePercentageIfSelected":"61%"}]}
            """));
        assertEquals(1, partial.selected);
        assertEquals(1, partial.reported);
        assertEquals("39% · 38 votes", partial.results.get(0));
        assertNull(partial.results.get(1));
        assertEquals(39f, partial.percentages.get(0), 0f);
        assertNull(partial.percentages.get(1));
        var complete = new PostPoll(JsonParser.parseString("""
            {"selectedChoiceIndex":1,"choices":[{"text":"One","voteCount":0},
              {"text":"Two","votePercentageText":"100%"}]}
            """));
        assertEquals(1, complete.selected);
        assertEquals(2, complete.reported);
        assertEquals("0", complete.results.get(0));
        assertEquals("100%", complete.results.get(1));
        assertNull(complete.percentages.get(0));
        assertEquals(100f, complete.percentages.get(1), 0f);
        var localized = new PostPoll(JsonParser.parseString("""
            {"choices":[{"text":"One","votePercentageText":"12,5 %"},
              {"text":"Two","votePercentageText":"<1%"},{"text":"Three","votePercentage":101}]}
            """));
        assertEquals(12.5f, localized.percentages.get(0), 0f);
        assertNull(localized.percentages.get(1));
        assertNull(localized.percentages.get(2));
    }

    @Test public void postDetailUsesServerDiscussionAndPublicEntitiesWithoutWriteActions() {
        var tv = PostDiscussion.detail(JsonParser.parseString("""
            {"comments":{"continuations":[{"nextContinuationData":{"continuation":"tv-discussion"}}]}}
            """).getAsJsonObject());
        assertEquals("tv-discussion", tv.next);
        var detail = PostDiscussion.publicDetail("""
            <script>var ytInitialData = {"contents":{"postId":"post","related":{"continuationCommand":{"token":"other"}},
              "sections":[{"itemSectionRenderer":{"targetId":"comments-section","contents":[
                {"continuationItemRenderer":{"continuationEndpoint":{"commandMetadata":{"webCommandMetadata":{"apiUrl":"/youtubei/v1/browse"}},
                  "continuationCommand":{"token":"discussion"}}}}]}}]},
              "commentsHeaderRenderer":{"createCommentEndpoint":{"createCommentParams":"create"}}};</script>
            """, "post");
        assertEquals("discussion", detail.next);
        assertFalse(detail.nextUsesWatch);
        assertEquals("create", detail.createParams);
        var page = PostDiscussion.parse(JsonParser.parseString("""
            {"onResponseReceivedCommands":[{"reloadContinuationItemsCommand":{"continuationItems":[
              {"commentsHeaderRenderer":{"countText":{"runs":[{"text":"33"},{"text":" комментария"}]},
                "createRenderer":{"submitButton":{"serviceEndpoint":{"createCommentEndpoint":{"params":"top-command"}}}}}},
              {"commentThreadRenderer":{"commentViewModel":{"commentViewModel":{"commentKey":"key","toolbarSurfaceKey":"toolbar"}}}}
            ]}}],"frameworkUpdates":{"entityBatchUpdate":{"mutations":[
              {"entityKey":"key","payload":{"commentEntityPayload":{"author":{"displayName":"Reader"},
                "properties":{"commentId":"c","content":{"content":"Message"}}}}},
              {"entityKey":"toolbar","payload":{"commentToolbarSurfaceEntityPayload":{"replyCommand":{"innertubeCommand":{
                "createCommentReplyDialogEndpoint":{"dialog":{"replyButton":{"serviceEndpoint":{"createCommentReplyEndpoint":{"params":"reply"}}}}}}}}}}
            ]}}}
            """).getAsJsonObject());
        assertEquals("33", PostDiscussion.countLabel(page.count));
        assertEquals("1,2 тыс.", PostDiscussion.countLabel("Комментарии 1,2 тыс."));
        assertNull(PostDiscussion.countLabel("Комментарии"));
        assertEquals("top-command", page.createParams);
        assertEquals("Message", page.rows.get(0).message);
        assertEquals("Reader", page.rows.get(0).author);
        assertEquals("reply", page.rows.get(0).replyParams);
        page.restrictToReading();
        assertTrue(page.readOnly);
        assertNull(page.createParams);
        assertNull(page.rows.get(0).replyParams);
        assertEquals(1, page.rows.size());
    }

    @Test public void failedDetailStillChecksOnlyMatchingChannelThread() {
        var channel = JsonParser.parseString("""
            {"contents":[{"postThreadRenderer":{"post":{"postRenderer":{"postId":"other"}}}},
              {"postThreadRenderer":{"post":{"postRenderer":{"postId":"target"}},
                "comments":{"nextContinuationData":{"continuation":"discussion"}}}}]}
            """);
        int[] reads = {0, 0};
        var source = PostDetailRead.resolve(() -> {
            reads[0]++;
            throw new PostDetailRead.ReadFailure();
        }, data -> PostDiscussion.detail(data).next != null, () -> {
            reads[1]++;
            return ChannelPosts.actionThread(channel, "target");
        });
        assertArrayEquals(new int[]{1, 1}, reads);
        assertEquals("discussion", PostDiscussion.detail(source).next);
        assertNull(PostDetailRead.resolve(() -> { throw new PostDetailRead.ReadFailure(); },
                data -> true, () -> ChannelPosts.actionThread(channel, "missing")));
    }

    @Test public void creatorPreviewIsBoundedAndInlinePagesSurviveCollapseUntilSort() {
        var page = PostDiscussion.parse(JsonParser.parseString("""
            {"onResponseReceivedEndpoints":[{"reloadContinuationItemsCommand":{"continuationItems":[
              {"commentThreadRenderer":{"commentViewModel":{"commentViewModel":{"commentKey":"top"}},
                "replies":{"commentRepliesRenderer":{"viewRepliesCreatorThumbnail":{"thumbnails":[{"url":"//example.org/icon"}]},
                  "contents":[{"continuationItemRenderer":{"continuationEndpoint":{"continuationCommand":{"token":"first"}}}}]}}}},
              {"commentThreadRenderer":{"comment":{"commentRenderer":{"commentId":"b","contentText":"Second"}},
                "replies":{"commentRepliesRenderer":{"viewRepliesCreatorThumbnail":{},
                  "contents":[{"continuationItemRenderer":{"continuationEndpoint":{"continuationCommand":{"token":"second"}}}}]}}}},
              {"commentThreadRenderer":{"commentViewModel":{"commentViewModel":{"commentKey":"third"}},
                "replies":{"commentRepliesRenderer":{"contents":[{"commentRenderer":{"commentId":"preview","contentText":"Inline",
                  "createReplyParams":"reply"}}]}}}}
            ]}}],"frameworkUpdates":{"entityBatchUpdate":{"mutations":[
              {"entityKey":"top","payload":{"commentEntityPayload":{"properties":{"commentId":"a","content":{"content":"First"}},
                "toolbar":{"replyCount":3}}}},
              {"entityKey":"third","payload":{"commentEntityPayload":{"properties":{"commentId":"c","content":{"content":"Third"}}}}}
            ]}}}
            """).getAsJsonObject());
        var threads = new PostDiscussion.Threads();
        var first = threads.append(page, true);
        assertSame(page.rows.get(0), first);
        assertEquals("3", first.replyCount);
        assertEquals("first", first.replies);
        assertFalse(page.rows.get(1).expanded);
        var third = page.rows.get(2);
        assertEquals("Third", third.message);
        assertEquals("Inline", third.children.get(0).message);
        assertSame(third.children.get(0), threads.visible.get(4));
        page.restrictToReading();
        assertNull(third.children.get(0).replyParams);
        var replies = PostDiscussion.parse(JsonParser.parseString("""
            {"onResponseReceivedEndpoints":[{"appendContinuationItemsAction":{"continuationItems":[
              {"commentViewModel":{"commentViewModel":{"commentKey":"answer"}}},
              {"continuationItemRenderer":{"continuationEndpoint":{"continuationCommand":{"token":"more"}}}}
            ]}}],"frameworkUpdates":{"entityBatchUpdate":{"mutations":[
              {"entityKey":"answer","payload":{"commentEntityPayload":{"author":{"displayName":"From server"},
                "properties":{"commentId":"r","content":{"content":"Reply"}}}}}
            ]}}}
            """).getAsJsonObject());
        first.appendReplies(replies);
        threads.refresh(first);
        assertSame(first.children.get(0), threads.visible.get(1));
        assertEquals("From server", first.children.get(0).author);
        assertEquals("more", first.replies);
        first.expanded = false;
        threads.refresh(first);
        assertSame(page.rows.get(1), threads.visible.get(1));
        assertTrue(threads.visible.contains(third.children.get(0)));
        first.expanded = true;
        threads.refresh(first);
        assertSame(first.footer, threads.visible.get(2));
        first.appendReplies(PostDiscussion.parse(JsonParser.parseString("""
            {"continuationContents":{"commentRepliesContinuation":{"contents":[
              {"commentRenderer":{"commentId":"r","contentText":"Reply"}},
              {"commentRenderer":{"commentId":"s","contentText":"Another reply"}}]}}}
            """).getAsJsonObject()));
        threads.refresh(first);
        assertEquals(2, first.children.size());
        assertNull(first.replies);
        assertSame(first.children.get(1), threads.visible.get(2));
        threads.clear();
        var sorted = PostDiscussion.parse(JsonParser.parseString("""
            {"contents":[{"commentRenderer":{"commentId":"new","contentText":"Newest"}}]}
            """).getAsJsonObject());
        threads.append(sorted, true);
        threads.refresh(first);
        assertEquals(1, threads.visible.size());
        assertSame(sorted.rows.get(0), threads.visible.get(0));
    }

    @Test public void threadKeepsReplyCursorAndWriteParamsSeparateFromPage() {
        var page = PostDiscussion.parse(JsonParser.parseString("""
            {"onResponseReceivedEndpoints":[{"reloadContinuationItemsCommand":{"continuationItems":[
              {"commentsHeaderRenderer":{"createCommentParams":"post-token"}},
              {"commentThreadRenderer":{"comment":{"commentRenderer":{"commentId":"c","contentText":"message",
                "reply":{"createReplyParams":"reply-token"}}},"replies":{"continuationCommand":{"token":"thread","request":"CONTINUATION_REQUEST_TYPE_WATCH_NEXT"}}}},
              {"continuationItemRenderer":{"continuationCommand":{"token":"next"}}}
            ]}}]}
            """).getAsJsonObject());
        assertEquals("post-token", page.createParams);
        assertEquals("reply-token", page.rows.get(0).replyParams);
        assertEquals("thread", page.rows.get(0).replies);
        assertTrue(page.rows.get(0).repliesUseWatch);
        assertFalse(page.nextUsesWatch);
        assertEquals("next", page.next);
        var threads = new PostDiscussion.Threads();
        threads.append(page, true);
        var later = PostDiscussion.parse(JsonParser.parseString("""
            {"onResponseReceivedEndpoints":[{"appendContinuationItemsAction":{"continuationItems":[
              {"commentRenderer":{"commentId":"c","contentText":"message"}},
              {"commentThreadRenderer":{"comment":{"commentRenderer":{"commentId":"d","contentText":"second"}},
                "replies":{"commentRepliesRenderer":{"contents":[
                  {"commentThreadRenderer":{"comment":{"commentRenderer":{"commentId":"child","contentText":"preview"}},
                    "replies":{"continuationCommand":{"token":"deeper"}}}}
                ]}}}},
              {"continuationItemRenderer":{"continuationCommand":{"token":"last"}}}
            ]}}]}
            """).getAsJsonObject());
        assertNull(threads.append(later, false));
        assertEquals(2, threads.roots.size());
        assertNull(threads.roots.get(1).replies);
        assertEquals("deeper", threads.roots.get(1).children.get(0).replies);
        assertEquals("last", later.next);
    }
}
