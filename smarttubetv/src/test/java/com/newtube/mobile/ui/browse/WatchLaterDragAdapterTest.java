package com.newtube.mobile.ui.browse;

import static org.junit.Assert.*;

import android.app.Application;

import androidx.recyclerview.widget.RecyclerView;

import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;

import java.util.Arrays;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, manifest = Config.NONE, application = Application.class)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class WatchLaterDragAdapterTest {
    @Test public void dragMoveUpdatesTheListBeforeNotifyingRecyclerView() {
        VideoCardAdapter adapter = new VideoCardAdapter(null);
        Video a = video("a"), b = video("b"), c = video("c");
        adapter.setCompact(true, true);
        adapter.submitList(Arrays.asList(a, b, c));
        int[] moves = {0};
        adapter.registerAdapterDataObserver(new RecyclerView.AdapterDataObserver() {
            @Override public void onItemRangeMoved(int from, int to, int count) {
                assertEquals(Arrays.asList(b, c, a), adapter.getCurrentList());
                moves[0]++;
            }
        });
        adapter.moveCompactItem(0, 2);
        assertEquals(1, moves[0]);
    }

    @Test public void failureRestoresTheOriginalListSynchronously() {
        VideoCardAdapter adapter = new VideoCardAdapter(null);
        Video a = video("a"), b = video("b");
        adapter.setCompact(true, true);
        adapter.submitList(Arrays.asList(a, b));
        adapter.moveCompactItem(1, 0);
        boolean[] committed = {false};
        adapter.submitList(Arrays.asList(a, b), () -> {
            assertEquals(Arrays.asList(a, b), adapter.getCurrentList());
            committed[0] = true;
        });
        assertTrue(committed[0]);
        assertEquals(2, adapter.getItemCount());
    }

    private static Video video(String id) {
        Video video = new Video();
        video.videoId = id;
        video.title = id;
        return video;
    }
}
