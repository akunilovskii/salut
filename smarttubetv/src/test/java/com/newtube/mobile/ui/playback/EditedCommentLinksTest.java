package com.newtube.mobile.ui.playback;

import static org.junit.Assert.assertEquals;

import android.app.Application;
import android.text.Spanned;
import android.text.style.ClickableSpan;
import android.view.View;

import com.liskovsoft.mediaserviceinterfaces.data.CommentItem;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, manifest = Config.NONE, application = Application.class)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class EditedCommentLinksTest {
    @Test
    public void rebindingAfterAnEditOpensTheUrlAndSeeksAtTheNewOffsets() {
        String url = "https://example.com/chapter?at=1:23";
        String original = "Start 1:23 " + url;
        String edited = "A longer caption with 1:23 and " + url;
        String videoId = "video";
        CommentItem item = (CommentItem) Proxy.newProxyInstance(CommentItem.class.getClassLoader(),
                new Class<?>[] {CommentItem.class}, (proxy, method, args) -> {
                    if (method.getName().equals("getMessage")) {
                        return original;
                    }
                    return method.getReturnType() == boolean.class ? false : null;
                });
        List<CommentItem.Span> tapped = new ArrayList<>();
        CommentsAdapter.Listener listener = (CommentsAdapter.Listener) Proxy.newProxyInstance(
                CommentsAdapter.Listener.class.getClassLoader(), new Class<?>[] {CommentsAdapter.Listener.class},
                (proxy, method, args) -> {
                    if (method.getName().equals("onLinkClicked")) {
                        tapped.add((CommentItem.Span) args[0]);
                    }
                    return null;
                });
        CommentsAdapter.Entry entry = new CommentsAdapter.Entry(item, true);
        assertEquals(original, entry.styledText(listener, 0).toString());

        entry.setEditedMessage(edited, CommentsAdapter.editedMessageSpans(edited, videoId));
        Spanned rebound = (Spanned) entry.styledText(listener, 0);
        assertEquals(edited, rebound.toString());
        assertEquals(2, rebound.getSpans(0, rebound.length(), ClickableSpan.class).length);

        clickAt(rebound, edited.indexOf("1:23"));
        clickAt(rebound, edited.indexOf(url));
        assertEquals(videoId, tapped.get(0).videoId);
        assertEquals(83, tapped.get(0).startTimeSeconds);
        assertEquals(url, tapped.get(1).url);
    }

    private static void clickAt(Spanned text, int index) {
        ClickableSpan[] links = text.getSpans(index, index + 1, ClickableSpan.class);
        assertEquals(1, links.length);
        assertEquals(index, text.getSpanStart(links[0]));
        links[0].onClick(new View(RuntimeEnvironment.getApplication()));
    }
}
