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
import com.liskovsoft.youtubeapi.browse.v2.PostDiscussion;
import com.liskovsoft.youtubeapi.browse.v2.PostDiscussion.Row;
import com.liskovsoft.smartyoutubetv2.tv.BuildConfig;
import com.liskovsoft.youtubeapi.service.ChannelStateService;
import com.liskovsoft.youtubeapi.service.YouTubeSignInService;
import io.reactivex.rxjava3.android.schedulers.AndroidSchedulers;
import io.reactivex.rxjava3.core.Single;
import io.reactivex.rxjava3.disposables.Disposable;
import io.reactivex.rxjava3.schedulers.Schedulers;
import java.util.ArrayList;
import java.util.List;

/** Post-specific continuation and compose parameters, using the watch page composer. */
public final class PostCommentsSheet {
    private static final boolean DIAGNOSTICS = BuildConfig.DEBUG || BuildConfig.PRIVATE_PREVIEW;
    private final String owner = ChannelStateService.accountKey();
    private final Activity host;
    private final BottomSheetDialog dialog;
    private final String channel, post;
    private final RecyclerView list;
    private final TextView title, sort, status, compose;
    private final Rows adapter = new Rows();
    private final List<Row> rows = new ArrayList<>();
    private String count, next, createParams;
    private boolean newest, nextUsesWatch, publicOnly;
    private Row parent;
    private Disposable read, write;
    private CommentComposer composer;

    public static void open(View anchor, String channel, String post, String count) {
        android.content.Context context = anchor.getContext();
        while (context instanceof android.content.ContextWrapper && !(context instanceof Activity)) {
            context = ((android.content.ContextWrapper) context).getBaseContext();
        }
        if (context instanceof Activity) new PostCommentsSheet((Activity) context, channel, post, count).show();
    }

    private PostCommentsSheet(Activity host, String channel, String post, String count) {
        this.host = host;
        this.channel = channel;
        this.post = post;
        this.count = PostDiscussion.countLabel(count);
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
                        && layout.findLastVisibleItemPosition() >= rows.size() - 4) load(next, nextUsesWatch);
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
        dialog.setOnKeyListener((d, code, event) -> {
            if (code != android.view.KeyEvent.KEYCODE_BACK || parent == null) return false;
            if (event.getAction() == android.view.KeyEvent.ACTION_UP) open(null);
            return true;
        });
        dialog.setOnDismissListener(d -> {
            if (read != null) read.dispose();
            if (write != null) write.dispose();
            if (composer != null) composer.dismiss();
        });
    }

    private void show() {
        dialog.show();
        open(null);
    }

    private boolean switchSort(boolean latest) {
        newest = latest;
        open(null);
        return true;
    }

    private void open(Row thread) {
        if (read != null) read.dispose();
        parent = thread;
        if (thread == null) {
            publicOnly = false;
            createParams = null;
        }
        next = null;
        rows.clear();
        if (thread != null) rows.add(thread);
        adapter.notifyDataSetChanged();
        list.scrollToPosition(0);
        sort.setText(thread != null ? R.string.mobile_comments_title :
                newest ? R.string.mobile_comments_sort_newest : R.string.mobile_comments_sort_top);
        if (thread != null) sort.setOnClickListener(v -> open(null));
        else sort.setOnClickListener(this::showSort);
        updateTitle();
        compose.setVisibility(View.GONE);
        load(thread == null ? null : thread.replies, thread != null && thread.repliesUseWatch);
    }

    private void showSort(View view) {
        PopupMenu menu = new PopupMenu(host, view);
        menu.getMenu().add(R.string.mobile_comments_sort_top).setOnMenuItemClickListener(i -> switchSort(false));
        menu.getMenu().add(R.string.mobile_comments_sort_newest).setOnMenuItemClickListener(i -> switchSort(true));
        menu.show();
    }

    private void updateTitle() {
        title.setText(parent != null ? host.getString(R.string.mobile_comments_replies_title) :
                host.getString(R.string.mobile_comments_title) + (count == null ? "" : " " + count));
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
                        createParams = page.createParams;
                        String number = PostDiscussion.countLabel(page.count);
                        if (number != null) count = number;
                        updateTitle();
                    }
                    if ((page.readOnly || !owner.equals(ChannelStateService.accountKey())) && !publicOnly) {
                        publicOnly = true;
                        createParams = null;
                        for (Row row : rows) row.replyParams = null;
                        adapter.notifyDataSetChanged();
                    }
                    if (publicOnly) page.restrictToReading();
                    String params = publicOnly ? null : parent == null ? createParams : parent.replyParams;
                    compose.setVisibility(params == null ? View.GONE : View.VISIBLE);
                    compose.setText(parent == null ? R.string.mobile_comments_add_hint : R.string.mobile_comments_reply_hint);
                    compose.setOnClickListener(v -> edit(params, parent != null));
                    next = java.util.Objects.equals(cursor, page.next) ? null : page.next;
                    nextUsesWatch = page.nextUsesWatch;
                    int start = rows.size();
                    rows.addAll(page.rows);
                    adapter.notifyItemRangeInserted(start, page.rows.size());
                    status.setVisibility(rows.isEmpty() ? View.VISIBLE : View.GONE);
                    status.setText(R.string.channel_no_comments);
                }, error -> {
                    read = null;
                    status.setText(R.string.channel_shelf_retry);
                    status.setOnClickListener(v -> load(cursor, watch));
                });
    }

    private void edit(String params, boolean reply) {
        if (publicOnly) return;
        if (!YouTubeSignInService.instance().isSigned()) {
            Toast.makeText(host, R.string.channel_signin, Toast.LENGTH_SHORT).show();
            return;
        }
        composer = new CommentComposer(host, reply ? R.string.mobile_comments_reply_hint :
                R.string.mobile_comments_add_hint, null, null, null, false, new CommentComposer.Callback() {
            @Override public void onClosed(CommentComposer sender, String draft) { composer = null; }
            @Override public void onSend(CommentComposer sender, String message) {
                sender.setSending(true);
                write = Single.fromCallable(() -> PostActions.submit(params, message, reply, owner, DIAGNOSTICS))
                        .subscribeOn(Schedulers.io()).observeOn(AndroidSchedulers.mainThread())
                        .subscribe(ok -> {
                            sender.finish();
                            Toast.makeText(host, reply ? R.string.mobile_comments_reply_posted :
                                    R.string.mobile_comments_posted, Toast.LENGTH_SHORT).show();
                            open(parent);
                        }, error -> {
                            sender.setSending(false);
                            Toast.makeText(host, R.string.channel_write_error, Toast.LENGTH_LONG).show();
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
        @Override public int getItemCount() { return rows.size(); }
        @Override public Holder onCreateViewHolder(ViewGroup group, int type) {
            LinearLayout box = new LinearLayout(host);
            box.setLayoutParams(new RecyclerView.LayoutParams(-1, -2));
            return new Holder(box);
        }
        @Override public void onBindViewHolder(Holder holder, int index) {
            Row row = rows.get(index);
            LinearLayout box = holder.box;
            box.removeAllViews();
            box.setPadding(dp(parent == null || row == parent ? 12 : 42), dp(10), dp(8), dp(6));
            ImageView avatar = new ImageView(host);
            box.addView(avatar, dp(34), dp(34));
            CommentsAdapter.loadAvatar(avatar, row.avatar, dp(34));
            LinearLayout body = new LinearLayout(host);
            body.setOrientation(LinearLayout.VERTICAL);
            box.addView(body, -1, -2);
            TextView meta = label(13);
            meta.setTextColor(host.getColor(R.color.mobile_color_on_surface_secondary));
            meta.setText((row.author == null ? "" : row.author) + (row.published == null ? "" : " · " + row.published));
            body.addView(meta);
            TextView message = label(15);
            message.setText(row.message);
            body.addView(message);
            LinearLayout actions = new LinearLayout(host);
            if (row.replyParams != null) {
                TextView reply = label(14);
                reply.setText(R.string.mobile_comments_reply);
                reply.setOnClickListener(v -> edit(row.replyParams, true));
                actions.addView(reply, -2, dp(44));
            }
            if (parent == null && row.replies != null) {
                TextView branch = label(14);
                branch.setText(host.getString(R.string.mobile_comments_replies_title) +
                        (row.replyCount == null ? "" : " " + row.replyCount));
                branch.setOnClickListener(v -> open(row));
                actions.addView(branch, -2, dp(44));
            }
            body.addView(actions);
        }
    }
}
