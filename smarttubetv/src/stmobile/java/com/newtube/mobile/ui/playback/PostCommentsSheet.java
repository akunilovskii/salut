package com.newtube.mobile.ui.playback;

import android.app.Activity;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.*;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.liskovsoft.smartyoutubetv2.tv.R;
import com.liskovsoft.youtubeapi.browse.v2.PostActions;
import com.liskovsoft.youtubeapi.browse.v2.PostCommentWrite;
import com.liskovsoft.youtubeapi.browse.v2.ChannelPosts.Post;
import com.liskovsoft.youtubeapi.browse.v2.PostDiscussion;
import com.liskovsoft.youtubeapi.browse.v2.PostDiscussion.Row;
import com.liskovsoft.smartyoutubetv2.tv.BuildConfig;
import com.liskovsoft.youtubeapi.service.ChannelStateService;
import com.liskovsoft.youtubeapi.service.YouTubeSignInService;
import io.reactivex.rxjava3.android.schedulers.AndroidSchedulers;
import io.reactivex.rxjava3.core.Single;
import io.reactivex.rxjava3.disposables.Disposable;
import io.reactivex.rxjava3.schedulers.Schedulers;
import io.reactivex.rxjava3.disposables.CompositeDisposable;

/** Post-specific continuation and compose parameters, using the watch page composer. */
public final class PostCommentsSheet {
    private static final boolean DIAGNOSTICS = BuildConfig.DEBUG || BuildConfig.PRIVATE_PREVIEW;
    private final String owner = ChannelStateService.accountKey();
    private final Activity host;
    private final BottomSheetDialog dialog;
    private final Post post;
    private final RecyclerView list;
    private final TextView title, sort, status, compose;
    private final Rows adapter = new Rows();
    private final PostDiscussion.Threads threads = new PostDiscussion.Threads();
    private final CompositeDisposable branches = new CompositeDisposable();
    private String count, next;
    private PostDiscussion discussion;
    private final java.util.Map<String, String> drafts = new java.util.HashMap<>();
    private boolean newest, nextUsesWatch, publicOnly;
    private Disposable read, write;
    private CommentComposer composer;

    public static void open(View anchor, Post post) {
        android.content.Context context = anchor.getContext();
        while (context instanceof android.content.ContextWrapper && !(context instanceof Activity)) {
            context = ((android.content.ContextWrapper) context).getBaseContext();
        }
        if (context instanceof Activity) new PostCommentsSheet((Activity) context, post).show();
    }

    private PostCommentsSheet(Activity host, Post post) {
        this.host = host;
        this.post = post;
        this.count = PostDiscussion.countLabel(post.comments);
        dialog = new BottomSheetDialog(host);
        LinearLayout box = new LinearLayout(host);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackgroundColor(com.newtube.mobile.ui.common.ThemeMode.color(host, R.attr.newtubeColorBackground));
        LinearLayout bar = new LinearLayout(host);
        title = label(18);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setSingleLine();
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        title.setPaddingRelative(dp(12), 0, dp(2), 0);
        bar.addView(title, new LinearLayout.LayoutParams(0, dp(56), 1));
        sort = label(14);
        sort.setPaddingRelative(dp(5), 0, dp(5), 0);
        bar.addView(sort, -2, dp(56));
        TextView close = label(24);
        close.setGravity(Gravity.CENTER);
        close.setText("×");
        close.setContentDescription(host.getString(R.string.mobile_comments_close));
        close.setOnClickListener(v -> dialog.dismiss());
        bar.addView(close, dp(52), dp(56));
        box.addView(bar);
        list = new RecyclerView(host);
        LinearLayoutManager layout = new LinearLayoutManager(host);
        list.setLayoutManager(layout);
        list.setAdapter(adapter);
        list.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override public void onScrolled(RecyclerView view, int dx, int dy) {
                if (next != null && read == null && status.getVisibility() == View.GONE
                        && layout.findLastVisibleItemPosition() >= threads.visible.size() - 4) load(next, nextUsesWatch);
            }
        });
        status = label(14);
        status.setGravity(Gravity.CENTER);
        box.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));
        box.addView(status, -1, dp(48));
        compose = label(16);
        box.addView(compose, -1, dp(56));
        int height = Math.round(host.getResources().getDisplayMetrics().heightPixels * .8f);
        dialog.setContentView(box, new ViewGroup.LayoutParams(-1, height));
        dialog.getBehavior().setPeekHeight(height);
        dialog.getBehavior().setState(BottomSheetBehavior.STATE_EXPANDED);
        dialog.setOnDismissListener(d -> {
            branches.dispose();
            if (read != null) read.dispose();
            if (write != null) write.dispose();
            if (composer != null) composer.dismiss();
        });
    }

    private void show() {
        dialog.show();
        reload();
    }

    private boolean switchSort(boolean latest) {
        newest = latest;
        reload();
        return true;
    }

    private void reload() {
        if (read != null) read.dispose();
        branches.clear();
        threads.clear();
        publicOnly = false;
        discussion = null;
        next = null;
        adapter.notifyDataSetChanged();
        list.scrollToPosition(0);
        sort.setText(newest ? R.string.mobile_comments_sort_newest : R.string.mobile_comments_sort_top);
        sort.setOnClickListener(this::showSort);
        updateTitle();
        compose.setVisibility(View.GONE);
        load(null, false);
    }

    private void showSort(View view) {
        PopupMenu menu = new PopupMenu(host, view);
        menu.getMenu().add(R.string.mobile_comments_sort_top).setOnMenuItemClickListener(i -> switchSort(false));
        menu.getMenu().add(R.string.mobile_comments_sort_newest).setOnMenuItemClickListener(i -> switchSort(true));
        menu.show();
    }

    private void updateTitle() {
        title.setText(host.getString(R.string.mobile_comments_title) + (count == null ? "" : " " + count));
    }

    private void load(String cursor, boolean watch) {
        status.setVisibility(View.VISIBLE);
        status.setText(R.string.channel_loading);
        status.setOnClickListener(null);
        boolean order = newest;
        boolean anonymous = publicOnly;
        read = Single.fromCallable(() -> PostActions.comments(post, order, cursor, watch, anonymous,
                        BuildConfig.PRIVATE_PREVIEW))
                .subscribeOn(Schedulers.io()).observeOn(AndroidSchedulers.mainThread())
                .subscribe(page -> {
                    read = null;
                    if (cursor == null) {
                        discussion = page;
                        String number = PostDiscussion.countLabel(page.count);
                        if (number != null) count = number;
                        updateTitle();
                    }
                    if ((page.readOnly || !owner.equals(ChannelStateService.accountKey())) && !publicOnly) {
                        publicOnly = true;
                        discussion.restrictToReading();
                        for (Row row : threads.roots) row.restrictToReading();
                        adapter.notifyDataSetChanged();
                    }
                    if (publicOnly) page.restrictToReading();
                    if (page.isClosed() && !discussion.isClosed()) {
                        discussion.closeWrites();
                        adapter.notifyDataSetChanged();
                    }
                    compose.setVisibility(target(null) == null ? View.GONE : View.VISIBLE);
                    compose.setText(R.string.mobile_comments_add_hint);
                    compose.setOnClickListener(v -> edit(null));
                    next = java.util.Objects.equals(cursor, page.next) ? null : page.next;
                    nextUsesWatch = page.nextUsesWatch;
                    int start = threads.visible.size();
                    Row auto = threads.append(page, cursor == null);
                    adapter.notifyItemRangeInserted(start, threads.visible.size() - start);
                    status.setVisibility(threads.roots.isEmpty() ? View.VISIBLE : View.GONE);
                    if (auto != null) loadReplies(auto);
                    status.setText(R.string.channel_no_comments);
                }, error -> {
                    read = null;
                    status.setText(R.string.channel_shelf_retry);
                    status.setOnClickListener(v -> load(cursor, watch));
                });
    }

    private void refresh(Row row) {
        int index = threads.visible.indexOf(row);
        if (index < 0) return;
        int oldSize = threads.visible.size();
        threads.refresh(row);
        int delta = threads.visible.size() - oldSize;
        // Keep the parent anchored. On pagination the old footer becomes the first new reply.
        int after = index + 1;
        int count = row.expanded ? row.children.size() + (row.replies == null ? 0 : 1) : 0;
        if (delta > 0) adapter.notifyItemRangeInserted(after + count - delta, delta);
        if (delta < 0) adapter.notifyItemRangeRemoved(after + count, -delta);
        adapter.notifyItemChanged(index, Boolean.TRUE);
        if (count > 0) adapter.notifyItemRangeChanged(after, count, Boolean.TRUE);
    }

    private void loadReplies(Row row) {
        if (row.loading || row.replies == null || !threads.roots.contains(row)) return;
        row.loading = true;
        row.failed = false;
        refresh(row);
        String token = row.replies;
        boolean watch = row.repliesUseWatch, order = newest, anonymous = publicOnly;
        branches.add(Single.fromCallable(() -> PostActions.comments(post, order, token, watch, anonymous,
                        BuildConfig.PRIVATE_PREVIEW))
                .subscribeOn(Schedulers.io()).observeOn(AndroidSchedulers.mainThread())
                .subscribe(page -> {
                    if (publicOnly || !owner.equals(ChannelStateService.accountKey())) page.restrictToReading();
                    row.appendReplies(page);
                    refresh(row);
                }, error -> {
                    row.loading = false;
                    row.failed = true;
                    refresh(row);
                }));
    }

    private PostCommentWrite target(Row row) {
        if (discussion == null) return null;
        return PostCommentWrite.forTarget(post, discussion, row, owner,
                ChannelStateService.accountKey(), YouTubeSignInService.instance().isSigned());
    }

    private void edit(Row row) {
        if (target(row) == null || composer != null) return;
        boolean reply = row != null;
        String key = reply ? row.id : null;
        composer = new CommentComposer(host, reply ? R.string.mobile_comments_reply_hint :
                R.string.mobile_comments_add_hint, drafts.get(key), null, null, false, new CommentComposer.Callback() {
            @Override public void onClosed(CommentComposer sender, String draft) {
                if (draft == null || draft.isEmpty()) drafts.remove(key);
                else drafts.put(key, draft);
                composer = null;
            }
            @Override public void onSend(CommentComposer sender, String message) {
                PostCommentWrite target = target(row);
                if (target == null) {
                    sender.showPostError(host);
                    return;
                }
                sender.setSending(true);
                write = Single.fromCallable(() -> PostActions.submit(target, message, DIAGNOSTICS))
                        .subscribeOn(Schedulers.io()).observeOn(AndroidSchedulers.mainThread())
                        .subscribe(result -> {
                            sender.finish();
                            Toast.makeText(host, reply ? R.string.mobile_comments_reply_posted :
                                    R.string.mobile_comments_posted, Toast.LENGTH_SHORT).show();
                            if (!reply) {
                                reload();
                            } else if (!result.rows.isEmpty()) {
                                Row root = row.root();
                                root.showPostedReply(result.rows.get(0));
                                refresh(root);
                            }
                        }, error -> {
                            sender.showPostError(host);
                        });
            }
        });
        composer.show();
    }

    private int dp(int n) { return Math.round(n * host.getResources().getDisplayMetrics().density); }
    private TextView label(int size) {
        TextView text = new TextView(host);
        text.setGravity(Gravity.CENTER_VERTICAL);
        text.setTextSize(size);
        text.setTextColor(host.getColor(R.color.mobile_color_on_surface));
        text.setPadding(dp(12), dp(4), dp(12), dp(4));
        return text;
    }

    private static final class Holder extends RecyclerView.ViewHolder {
        final LinearLayout box;
        Holder(LinearLayout box) { super(box); this.box = box; }
    }

    private final class Rows extends RecyclerView.Adapter<Holder> {
        @Override public int getItemCount() { return threads.visible.size(); }
        @Override public Holder onCreateViewHolder(ViewGroup group, int type) {
            LinearLayout box = new LinearLayout(host);
            box.setLayoutParams(new RecyclerView.LayoutParams(-1, -2));
            return new Holder(box);
        }
        @Override public void onBindViewHolder(Holder holder, int index) {
            Object item = threads.visible.get(index);
            LinearLayout box = holder.box;
            box.removeAllViews();
            boolean nested = item instanceof PostDiscussion.Footer || ((Row) item).child;
            box.setPaddingRelative(dp(nested ? 28 : 12), 0, dp(8), 0);
            if (nested) {
                View line = new View(host);
                line.setBackgroundColor(host.getColor(R.color.mobile_color_on_surface_secondary));
                line.setAlpha(.35f);
                LinearLayout.LayoutParams rail = new LinearLayout.LayoutParams(dp(1), -1);
                rail.setMarginEnd(dp(13));
                box.addView(line, rail);
            }
            if (item instanceof PostDiscussion.Footer) {
                Row parent = ((PostDiscussion.Footer) item).parent;
                TextView more = label(14);
                more.setText(parent.loading ? R.string.channel_loading :
                        parent.failed ? R.string.channel_shelf_retry : R.string.post_more_replies);
                if (!parent.loading) more.setOnClickListener(v -> loadReplies(parent));
                box.addView(more, -1, dp(48));
                return;
            }
            Row row = (Row) item;
            ImageView avatar = new ImageView(host);
            LinearLayout.LayoutParams photo = new LinearLayout.LayoutParams(dp(34), dp(34));
            photo.topMargin = dp(10);
            box.addView(avatar, photo);
            CommentsAdapter.loadAvatar(avatar, row.avatar, dp(34));
            LinearLayout body = new LinearLayout(host);
            body.setOrientation(LinearLayout.VERTICAL);
            body.setPadding(0, dp(6), 0, dp(6));
            box.addView(body, -1, -2);
            TextView meta = label(13);
            meta.setTextColor(host.getColor(R.color.mobile_color_on_surface_secondary));
            meta.setText((row.author == null ? "" : row.author) + (row.published == null ? "" : " · " + row.published));
            body.addView(meta);
            TextView message = label(15);
            message.setText(row.message);
            body.addView(message);
            LinearLayout actions = new LinearLayout(host);
            if (target(row) != null) {
                TextView reply = label(14);
                reply.setText(R.string.mobile_comments_reply);
                reply.setOnClickListener(v -> edit(row));
                actions.addView(reply, -2, dp(44));
            }
            if (!row.child && row.hasReplies()) {
                TextView branch = label(14);
                String number = PostDiscussion.countLabel(row.replyCount);
                branch.setText(host.getString(row.expanded ? R.string.post_hide_replies : R.string.mobile_comments_replies_title)
                        + (number == null ? "" : " " + number));
                branch.setOnClickListener(v -> {
                    row.expanded = !row.expanded;
                    if (row.expanded && row.children.isEmpty() && !row.loading) loadReplies(row);
                    else refresh(row);
                });
                actions.addView(branch, -2, dp(44));
            }
            body.addView(actions);
        }
    }
}
