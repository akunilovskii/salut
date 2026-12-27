package com.newtube.mobile.ui.channel;

import android.view.View;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import com.liskovsoft.smartyoutubetv2.tv.R;
import com.liskovsoft.youtubeapi.browse.v2.ChannelPosts;
import com.liskovsoft.youtubeapi.browse.v2.PostsSource;
import com.newtube.mobile.ui.posts.PostAdapter;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import io.reactivex.rxjava3.core.Single;
import io.reactivex.rxjava3.disposables.Disposable;
import io.reactivex.rxjava3.android.schedulers.AndroidSchedulers;
import io.reactivex.rxjava3.schedulers.Schedulers;

final class ChannelPostsFeed {
    private final RecyclerView list;
    private final View retryDiscovery;
    private final Runnable tabs;
    private final List<ChannelPosts.Post> posts = new ArrayList<>();
    private final PostAdapter adapter;
    private Disposable request;
    private String channel, params, token;
    private boolean signedCursor;
    private boolean selected, loading, finished;

    ChannelPostsFeed(RecyclerView list, View retryDiscovery, Runnable tabs, Consumer<ChannelPosts.Post> play) {
        this.list = list;
        this.retryDiscovery = retryDiscovery;
        retryDiscovery.setOnClickListener(v -> load());
        this.tabs = tabs;
        adapter = new PostAdapter(posts, play, this::load);
        list.setLayoutManager(new LinearLayoutManager(list.getContext()));
        list.setAdapter(adapter);
    }

    boolean available() { return selected || params != null && !params.isEmpty(); }
    boolean selected() { return selected; }
    void dispose() { adapter.dispose(); if (request != null) request.dispose(); finished = true; }

    void reset(String id, boolean direct) {
        dispose();
        retryDiscovery.setVisibility(View.GONE);
        channel = id;
        params = token = null;
        signedCursor = false;
        posts.clear();
        adapter.reset(id);
        list.scrollToPosition(0);
        loading = finished = false;
        select(direct);
        if (!direct && id != null) load();
    }

    void select(boolean active) {
        selected = active;
        list.setVisibility(active ? View.VISIBLE : View.GONE);
        if (active && !finished && posts.isEmpty()) load();
    }

    private void load() {
        if (loading || finished || channel == null) return;
        retryDiscovery.setVisibility(View.GONE);
        loading = true;
        adapter.render(R.string.posts_loading);
        String id = channel;
        if (params == null) {
            request = Single.fromCallable(() -> PostsSource.params(id, com.liskovsoft.smartyoutubetv2.tv.BuildConfig.PRIVATE_PREVIEW))
                    .subscribeOn(Schedulers.io()).observeOn(AndroidSchedulers.mainThread())
                    .subscribe(value -> {
                        loading = false;
                        params = value;
                        tabs.run();
                        if (selected) load();
                    }, this::failed);
        } else if (params.isEmpty()) {
            loading = false;
            finished = true;
            adapter.render(R.string.channel_posts_unavailable);
        } else {
            String page = token;
            String endpoint = params;
            boolean signed = signedCursor;
            request = Single.fromCallable(() -> PostsSource.load(id, endpoint, page, signed,
                            com.liskovsoft.smartyoutubetv2.tv.BuildConfig.PRIVATE_PREVIEW))
                    .subscribeOn(Schedulers.io()).observeOn(AndroidSchedulers.mainThread())
                    .subscribe(result -> {
                        loading = false;
                        posts.addAll(result.posts);
                        signedCursor = result.signed;
                        token = result.next;
                        finished = token == null || token.equals(page);
                        adapter.render(!finished ? R.string.posts_more : posts.isEmpty() ? R.string.posts_empty : 0);
                    }, this::failed);
        }
    }

    private void failed(Throwable error) {
        loading = false;
        if (params == null && !selected) {
            retryDiscovery.setVisibility(View.VISIBLE);
        } else {
            adapter.render(R.string.posts_retry);
        }
    }
}
