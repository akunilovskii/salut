package com.newtube.mobile.ui.posts;

import android.graphics.Typeface;
import com.liskovsoft.youtubeapi.browse.v2.PostActions;
import com.liskovsoft.youtubeapi.browse.v2.PostPoll;
import com.liskovsoft.youtubeapi.service.YouTubeSignInService;
import com.newtube.mobile.ui.playback.PostCommentsSheet;
import com.newtube.mobile.ui.common.MobileSnackbar;
import com.liskovsoft.smartyoutubetv2.tv.BuildConfig;
import io.reactivex.rxjava3.android.schedulers.AndroidSchedulers;
import io.reactivex.rxjava3.core.Single;
import io.reactivex.rxjava3.disposables.CompositeDisposable;
import io.reactivex.rxjava3.schedulers.Schedulers;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.*;
import androidx.recyclerview.widget.RecyclerView;
import com.bumptech.glide.Glide;
import com.liskovsoft.smartyoutubetv2.tv.R;
import com.liskovsoft.youtubeapi.browse.v2.ChannelPosts.Post;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.graphics.Color;
import android.text.StaticLayout;
import android.text.SpannableString;
import android.text.style.ForegroundColorSpan;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.PagerSnapHelper;
import com.newtube.mobile.ui.common.ChannelAvatar;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.function.Consumer;

public final class PostAdapter extends RecyclerView.Adapter<PostAdapter.Card> {
    private static final boolean DIAGNOSTICS = BuildConfig.DEBUG || BuildConfig.PRIVATE_PREVIEW;
    private final List<Post> posts;
    private final Consumer<Post> play;
    private final Runnable more;
    private int status;

    public PostAdapter(List<Post> posts, Consumer<Post> play, Runnable more) {
        this.posts = posts;
        this.play = play;
        this.more = more;
    }

    public void render(int message) {
        status = message;
        notifyDataSetChanged();
    }

    @Override public int getItemCount() {
        return posts.size() + (status == 0 ? 0 : 1);
    }

    @Override public Card onCreateViewHolder(ViewGroup parent, int type) {
        return new Card(new LinearLayout(parent.getContext()));
    }

    @Override public void onBindViewHolder(Card card, int position) {
        card.cancelAvatar();
        card.box.removeAllViews();
        if (position == posts.size()) {
            TextView label = card.label(card.box.getContext().getString(status), 16);
            if (status == R.string.posts_retry) label.setOnClickListener(v -> more.run());
            if (status == R.string.posts_more) label.post(more);
            return;
        }
        Post post = posts.get(position);
        State state = states.computeIfAbsent(post, ignored -> new State());
        String link = post.id == null || !post.id.matches("[a-zA-Z0-9_-]+") ? null
                : "https://www.youtube.com/post/" + post.id;
        card.header(post, channel, link);
        if (post.body != null) card.body(post.body, state);
        if (!post.images.isEmpty()) card.gallery(post, state);
        if (post.videoId != null) {
            View.OnClickListener open = v -> play.accept(post);
            if (post.preview != null) {
                FrameLayout frame = card.frame(16f / 9);
                frame.addView(card.image(post.preview), -1, -1);
                frame.setOnClickListener(open);
            }
            TextView title = card.text(post.videoTitle == null ? post.videoId : post.videoTitle, 15, false);
            title.setTypeface(Typeface.DEFAULT_BOLD);
            card.icon(title, R.drawable.ic_mini_play);
            title.setOnClickListener(open);
            title.setMinimumHeight(card.dp(48));
            card.append(title, 0);
        }
        PostPoll poll = state.poll == null ? post.poll : state.poll;
        String owner = post.authorId != null ? post.authorId : channel;
        for (int i = 0; i < poll.labels.size(); i++) {
            int index = i;
            boolean chosen = poll.selected == i;
            if (DIAGNOSTICS) android.util.Log.d("PostPoll", "stage=render auth=" + poll.authMode
                    + " endpoint=" + poll.endpointClass(i) + " canVote=" + poll.canVote(i));
            String percent = poll.selected >= 0 ? poll.results.get(i) : null;
            String label = (chosen ? "✓  " : "") + poll.labels.get(i);
            TextView option = card.text(percent == null ? label : label + "   " + percent, 15, false);
            GradientDrawable border = new GradientDrawable();
            border.setColor(chosen ? card.divider : Color.TRANSPARENT);
            border.setStroke(card.dp(1), chosen ? card.primary : card.secondary);
            option.setBackground(border);
            option.setSelected(chosen);
            option.setMinimumHeight(card.dp(44));
            option.setPadding(card.dp(12), card.dp(6), card.dp(12), card.dp(6));
            if (owner != null && post.id != null && !chosen) {
                MobileSnackbar.bindAnchor(option, post);
                option.setOnClickListener(v -> vote(v, post, state, poll, index));
            }
            card.append(option, 6);
        }
        if (poll.total != null) card.append(card.text(poll.total, 14, true), 8);
        card.footer(post, link, owner);
    }

    private final CompositeDisposable writes = new CompositeDisposable();

    public void dispose() { writes.clear(); }

    private void vote(View option, Post post, State state, PostPoll poll, int index) {
        if (state.voting) return;
        android.content.Context context = option.getContext();
        MobileSnackbar.Anchor anchor = MobileSnackbar.anchor(option);
        java.util.function.IntConsumer notice = message -> MobileSnackbar.show(context,
                context.getString(message), null, null, MobileSnackbar.NOTICE_DURATION_MS, anchor);
        if (!YouTubeSignInService.instance().isSigned()) {
            notice.accept(R.string.channel_signin);
            return;
        }
        state.voting = true;
        writes.add(Single.fromCallable(() -> PostActions.vote(post, poll, index, DIAGNOSTICS, BuildConfig.PRIVATE_PREVIEW))
                .subscribeOn(Schedulers.io()).observeOn(AndroidSchedulers.mainThread())
                .subscribe(result -> {
                    state.voting = false;
                    if (result.selected != index) {
                        notice.accept(R.string.channel_no_result);
                        return;
                    }
                    state.poll = result;
                    int position = posts.indexOf(post);
                    if (position >= 0) notifyItemChanged(position);
                }, error -> {
                    state.voting = false;
                    notice.accept(error instanceof PostActions.VoteUnavailable
                            ? R.string.channel_no_vote : R.string.channel_write_error);
                }));
    }

    static final class State {
        boolean expanded, voting;
        PostPoll poll;
        int page;
    }

    // Post objects live for the entire feed, including pagination and row recycling.
    private final IdentityHashMap<Post, State> states = new IdentityHashMap<>();
    private String channel;

    public void reset(String channel) {
        this.channel = channel;
        dispose();
        states.clear();
    }

    @Override public void onViewRecycled(Card card) {
        card.cancelAvatar();
    }

    static final class Card extends RecyclerView.ViewHolder {
        final LinearLayout box;
        final int primary, secondary, divider;
        ChannelAvatar portrait;

        Card(LinearLayout view) {
            super(view);
            box = view;
            primary = view.getContext().getColor(R.color.mobile_color_on_surface);
            secondary = view.getContext().getColor(R.color.mobile_color_on_surface_secondary);
            divider = view.getContext().getColor(R.color.mobile_color_divider);
            box.setOrientation(LinearLayout.VERTICAL);
            box.setLayoutParams(new RecyclerView.LayoutParams(-1, -2));
        }

        int dp(int value) {
            return Math.round(value * box.getResources().getDisplayMetrics().density);
        }

        void append(View child, int gap) {
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
            params.setMargins(dp(12), dp(gap), dp(12), 0);
            box.addView(child, params);
        }

        TextView text(String value, int size, boolean muted) {
            TextView text = new TextView(box.getContext());
            text.setText(value);
            text.setTextSize(size);
            text.setTextColor(muted ? secondary : primary);
            text.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
            return text;
        }

        TextView label(String value, int size) {
            TextView label = text(value, size, true);
            label.setMinimumHeight(dp(48));
            label.setGravity(Gravity.CENTER);
            append(label, 0);
            return label;
        }

        void cancelAvatar() {
            if (portrait != null) portrait.cancel();
            portrait = null;
        }

        ImageButton action(int icon, int description) {
            ImageButton button = new ImageButton(box.getContext());
            button.setImageResource(icon);
            button.setColorFilter(primary);
            button.setContentDescription(box.getResources().getString(description));
            button.setBackgroundColor(Color.TRANSPARENT);
            button.setLayoutParams(new LinearLayout.LayoutParams(dp(48), dp(48)));
            return button;
        }

        void header(Post post, String channel, String link) {
            LinearLayout header = new LinearLayout(box.getContext());
            header.setGravity(Gravity.CENTER_VERTICAL);
            ImageView avatar = new ImageView(box.getContext());
            header.addView(avatar, dp(36), dp(36));
            portrait = new ChannelAvatar(avatar);
            portrait.bind(post.authorId != null ? post.authorId : channel, post.avatar);
            if (post.avatar == null) portrait.loadProfileIfMissing();
            LinearLayout info = new LinearLayout(box.getContext());
            info.setOrientation(LinearLayout.VERTICAL);
            info.setPaddingRelative(dp(12), 0, 0, 0);
            if (post.author != null) {
                TextView author = text(post.author, 16, false);
                author.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
                info.addView(author);
            }
            if (post.date != null) info.addView(text(post.date, 14, true));
            header.addView(info, new LinearLayout.LayoutParams(0, -2, 1));
            if (link != null) {
                ImageButton menu = action(R.drawable.ic_mobile_more_vert, R.string.posts_copy);
                menu.setOnClickListener(v -> {
                    PopupMenu popup = new PopupMenu(v.getContext(), v);
                    popup.getMenu().add(R.string.posts_copy);
                    popup.setOnMenuItemClickListener(item -> {
                        v.getContext().getSystemService(ClipboardManager.class)
                                .setPrimaryClip(ClipData.newPlainText(null, link));
                        return true;
                    });
                    popup.show();
                });
                header.addView(menu);
            }
            append(header, 12);
        }

        void body(String full, State state) {
            TextView body = text(full, 17, false);
            body.setLineSpacing(0, 1.18f);
            body.setBreakStrategy(android.text.Layout.BREAK_STRATEGY_SIMPLE);
            body.setMaxLines(state.expanded ? Integer.MAX_VALUE : 2);
            body.addOnLayoutChangeListener((v, l, t, r, b, oldL, oldT, oldR, oldB) -> {
                int width = r - l;
                if (width <= 0 || width == oldR - oldL) return;
                StaticLayout layout = StaticLayout.Builder.obtain(full, 0, full.length(),
                        body.getPaint(), width).setMaxLines(3).build();
                if (layout.getLineCount() <= 2) {
                    body.setText(full);
                    body.setOnClickListener(null);
                    body.setClickable(false);
                    return;
                }
                String suffix = "… " + box.getResources().getString(R.string.posts_expand);
                int start = layout.getLineStart(1);
                int end = layout.getLineVisibleEnd(1);
                float room = Math.max(0, width - body.getPaint().measureText(suffix));
                int keep = body.getPaint().breakText(full, start, end, true, room, null);
                String prefix = full.substring(0, start + keep);
                SpannableString shortText = new SpannableString(prefix + suffix);
                shortText.setSpan(new ForegroundColorSpan(secondary), prefix.length(), shortText.length(), 0);
                Runnable render = () -> {
                    body.setMaxLines(state.expanded ? Integer.MAX_VALUE : 2);
                    body.setText(state.expanded ? full : shortText);
                };
                render.run();
                body.setOnClickListener(clicked -> {
                    state.expanded = !state.expanded;
                    render.run();
                });
            });
            append(body, 8);
        }

        GradientDrawable rounded(int color, boolean border) {
            GradientDrawable shape = new GradientDrawable();
            shape.setCornerRadius(dp(12));
            shape.setColor(color);
            if (border) shape.setStroke(dp(1), divider);
            return shape;
        }

        FrameLayout frame(float ratio) {
            FrameLayout media = new FrameLayout(box.getContext()) {
                @Override protected void onMeasure(int width, int height) {
                    int pixels = Math.round(MeasureSpec.getSize(width) / ratio);
                    super.onMeasure(width, MeasureSpec.makeMeasureSpec(pixels, MeasureSpec.EXACTLY));
                }
            };
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
            params.topMargin = dp(10);
            box.addView(media, params);
            return media;
        }

        ImageView image(String url) {
            ImageView image = new ImageView(box.getContext());
            Glide.with(image).load(url).fitCenter().into(image);
            return image;
        }

        void gallery(Post post, State state) {
            int count = post.images.size();
            FrameLayout frame = frame(post.imageRatios.get(0));
            if (count == 1) {
                frame.addView(image(post.images.get(0)), -1, -1);
                return;
            }
            RecyclerView pages = new RecyclerView(box.getContext());
            pages.setNestedScrollingEnabled(false);
            LinearLayoutManager layout = new LinearLayoutManager(box.getContext(), RecyclerView.HORIZONTAL, false);
            pages.setLayoutManager(layout);
            pages.setAdapter(new RecyclerView.Adapter<RecyclerView.ViewHolder>() {
                @Override public int getItemCount() { return count; }
                @Override public RecyclerView.ViewHolder onCreateViewHolder(ViewGroup parent, int type) {
                    ImageView photo = new ImageView(parent.getContext());
                    photo.setLayoutParams(new RecyclerView.LayoutParams(-1, -1));
                    return new RecyclerView.ViewHolder(photo) {};
                }
                @Override public void onBindViewHolder(RecyclerView.ViewHolder holder, int index) {
                    Glide.with(holder.itemView).load(post.images.get(index)).fitCenter().into((ImageView) holder.itemView);
                }
            });
            PagerSnapHelper snap = new PagerSnapHelper();
            snap.attachToRecyclerView(pages);
            pages.scrollToPosition(state.page);
            frame.addView(pages, -1, -1);
            TextView counter = text("", 13, false);
            counter.setTextColor(Color.WHITE);
            counter.setBackground(rounded(0xB0000000, false));
            counter.setPadding(dp(9), dp(3), dp(9), dp(3));
            FrameLayout.LayoutParams corner = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.END);
            corner.topMargin = corner.rightMargin = dp(10);
            frame.addView(counter, corner);
            LinearLayout dots = new LinearLayout(box.getContext());
            dots.setGravity(Gravity.CENTER);
            for (int i = 0; i < count; i++) {
                View dot = new View(box.getContext());
                LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(dp(6), dp(6));
                params.leftMargin = params.rightMargin = dp(2);
                dots.addView(dot, params);
            }
            append(dots, 8);
            Runnable update = () -> {
                counter.setText((state.page + 1) + "/" + count);
                for (int i = 0; i < count; i++)
                    dots.getChildAt(i).setBackground(rounded(i == state.page ? primary : divider, false));
            };
            update.run();
            pages.addOnScrollListener(new RecyclerView.OnScrollListener() {
                @Override public void onScrolled(RecyclerView view, int dx, int dy) {
                    View current = snap.findSnapView(layout);
                    if (current == null) return;
                    int page = layout.getPosition(current);
                    if (page >= 0 && page != state.page) {
                        state.page = page;
                        update.run();
                    }
                }
            });
        }

        void icon(TextView label, int resource) {
            Drawable icon = box.getContext().getDrawable(resource).mutate();
            icon.setTint(label.getCurrentTextColor());
            icon.setBounds(0, 0, dp(22), dp(22));
            label.setCompoundDrawablesRelative(icon, null, null, null);
            label.setCompoundDrawablePadding(dp(6));
        }

        void footer(Post post, String link, String owner) {
            View.OnClickListener discussion = post.id == null || owner == null ? null : v ->
                    PostCommentsSheet.open(v, owner, post.id, post.comments);
            LinearLayout counts = new LinearLayout(box.getContext());
            counts.setGravity(Gravity.CENTER_VERTICAL);
            counts.setMinimumHeight(dp(56));
            if (post.likes != null) {
                TextView likes = text(post.likes, 14, false);
                likes.setContentDescription(box.getResources().getString(R.string.mobile_watch_likes_count, post.likes));
                icon(likes, R.drawable.ic_watch_thumb_up_outline);
                counts.addView(likes);
            }
            counts.addView(new Space(box.getContext()), new LinearLayout.LayoutParams(0, 1, 1));
            if (link != null) {
                ImageButton share = action(R.drawable.ic_watch_share, R.string.mobile_watch_share);
                share.setOnClickListener(v -> {
                    Intent intent = new Intent(Intent.ACTION_SEND).setType("text/plain")
                            .putExtra(Intent.EXTRA_TEXT, link);
                    v.getContext().startActivity(Intent.createChooser(intent, null));
                });
                counts.addView(share);
            }
            String caption = box.getResources().getString(R.string.posts_comments);
            if (post.comments != null || discussion != null) {
                TextView comments = text(post.comments, 14, false);
                comments.setContentDescription(post.comments == null ? caption : caption + " " + post.comments);
                comments.setMinimumHeight(dp(48));
                comments.setMinimumWidth(dp(48));
                if (discussion != null) comments.setOnClickListener(discussion);
                icon(comments, R.drawable.ic_watch_comment);
                counts.addView(comments);
            }
            if (counts.getChildCount() > 1) append(counts, 0);
            if (post.comment != null) {
                LinearLayout preview = new LinearLayout(box.getContext());
                preview.setOrientation(LinearLayout.VERTICAL);
                preview.setBackground(rounded(0xFF272727, false));
                preview.setPadding(dp(12), dp(10), dp(12), dp(12));
                TextView heading = text(caption, 14, false);
                heading.setTextColor(Color.WHITE);
                heading.setTypeface(Typeface.DEFAULT_BOLD);
                preview.addView(heading);
                LinearLayout row = new LinearLayout(box.getContext());
                row.setPadding(0, dp(8), 0, 0);
                if (post.commentAvatar != null) {
                    ImageView avatar = new ImageView(box.getContext());
                    row.addView(avatar, dp(24), dp(24));
                    Glide.with(avatar).load(post.commentAvatar).circleCrop().into(avatar);
                }
                TextView sample = text(post.comment, 14, false);
                sample.setTextColor(Color.WHITE);
                sample.setMaxLines(2);
                sample.setEllipsize(android.text.TextUtils.TruncateAt.END);
                if (post.commentAvatar != null) sample.setPaddingRelative(dp(10), 0, 0, 0);
                row.addView(sample);
                preview.addView(row);
                if (discussion != null) preview.setOnClickListener(discussion);
                append(preview, 0);
            }
            View line = new View(box.getContext());
            line.setBackgroundColor(divider);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, dp(1));
            if (post.comment != null || counts.getChildCount() == 1) params.topMargin = dp(12);
            box.addView(line, params);
        }
    }
}
