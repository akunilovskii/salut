package com.newtube.mobile.ui.channel;

import android.graphics.Color;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.*;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import com.bumptech.glide.Glide;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.tv.R;
import com.liskovsoft.youtubeapi.browse.v2.ChannelClips;
import com.liskovsoft.youtubeapi.browse.v2.PostsSource;
import com.newtube.mobile.ui.playback.MiniPlayerListInset;
import java.text.DateFormat;
import java.util.*;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import io.reactivex.rxjava3.core.Single;
import io.reactivex.rxjava3.disposables.Disposable;
import io.reactivex.rxjava3.android.schedulers.AndroidSchedulers;
import io.reactivex.rxjava3.schedulers.Schedulers;

/** A dedicated channel surface. Never changes filtering in the shared video adapter. */
final class ChannelShelf extends RecyclerView.Adapter<ChannelShelf.Holder> {
    private final MobileChannelActivity host;
    private final boolean shorts;
    private final Runnable changed;
    private final BiConsumer<Video, List<Video>> open;
    private final Consumer<Video> menu;
    private final RecyclerView list;
    private final GridLayoutManager layout;
    private final TextView[] chips = new TextView[3];
    private final LinearLayout root;
    private final TextView retry;
    private final View discoveryRetry;
    final List<Video> source = new ArrayList<>();
    private final List<Video> visible = new ArrayList<>();
    private String[] sorts = new String[3];
    private String channel, next, author;
    private int selected;
    private Disposable request;

    ChannelShelf(MobileChannelActivity host, boolean shorts, View sibling, Runnable changed,
                 Runnable moreNative, BiConsumer<Video, List<Video>> open, Consumer<Video> menu) {
        this.host = host;
        this.shorts = shorts;
        this.changed = changed;
        this.open = open;
        this.menu = menu;
        root = new LinearLayout(host);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setVisibility(View.GONE);
        root.setBackgroundColor(com.newtube.mobile.ui.common.ThemeMode.color(host, R.attr.newtubeColorBackground));
        ((ViewGroup) sibling.getParent()).addView(root, -1, -1);
        if (shorts) {
            LinearLayout bar = new LinearLayout(host);
            int[] names = {R.string.channel_latest, R.string.channel_popular, R.string.channel_oldest};
            for (int i = 0; i < names.length; i++) {
                final int index = i;
                TextView chip = label(14);
                chips[i] = chip;
                chip.setGravity(Gravity.CENTER);
                chip.setText(names[i]);
                chip.setOnClickListener(v -> sort(index));
                bar.addView(chip, new LinearLayout.LayoutParams(0, dp(48), 1));
            }
            root.addView(bar);
        }
        discoveryRetry = shorts ? host.findViewById(R.id.channel_shorts_retry) : null;
        if (discoveryRetry != null) {
            discoveryRetry.setOnClickListener(v -> load(null, 0, true));
        }
        retry = label(14);
        retry.setGravity(Gravity.CENTER);
        retry.setText(R.string.channel_shelf_retry);
        retry.setVisibility(View.GONE);
        root.addView(retry, -1, dp(48));
        list = new RecyclerView(host);
        layout = new GridLayoutManager(host, shorts ? 3 : 1);
        list.setLayoutManager(layout);
        list.setAdapter(this);
        root.addView(list, -1, -1);
        MiniPlayerListInset.attach(host.findViewById(R.id.mobile_mini_player), list);
        list.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override public void onScrolled(RecyclerView view, int dx, int dy) {
                if (dy >= 0 && root.isShown() && layout.findLastVisibleItemPosition() >= visible.size() - 6) {
                    if (next != null && retry.getVisibility() != View.VISIBLE) load(next, selected, false);
                    else if (next == null && dy > 0) moreNative.run();
                }
            }
        });
    }

    void dispose() { if (request != null) request.dispose(); }

    void reset(String id) {
        dispose();
        channel = id;
        if (discoveryRetry != null) discoveryRetry.setVisibility(View.GONE);
        author = next = null;
        retry.setVisibility(View.GONE);
        selected = 0;
        sorts = new String[3];
        source.clear();
        submit(source);
        show(false);
        top();
        if (id != null) load(null, 0, true);
    }

    void submit(List<Video> videos) {
        visible.clear();
        visible.addAll(videos);
        notifyDataSetChanged();
    }

    void retryNative(Runnable action) {
        retry.setVisibility(View.VISIBLE);
        retry.setOnClickListener(v -> {
            retry.setVisibility(View.GONE);
            action.run();
        });
    }

    void show(boolean active) { root.setVisibility(active ? View.VISIBLE : View.GONE); }
    void top() { list.scrollToPosition(0); }

    private void sort(int index) {
        if (selected == index) return;
        dispose();
        load(sorts[index], index, true);
    }

    private void load(String token, int order, boolean replace) {
        if (request != null && !request.isDisposed()) return;
        retry.setVisibility(View.GONE);
        if (discoveryRetry != null) discoveryRetry.setVisibility(View.GONE);
        String id = channel;
        request = Single.fromCallable(() -> PostsSource.clips(id, shorts, token))
                .subscribeOn(Schedulers.io()).observeOn(AndroidSchedulers.mainThread())
                .subscribe(page -> {
                    request = null;
                    if (replace && order != selected && page.clips.isEmpty()) {
                        retryNative(() -> load(token, order, true));
                        return;
                    }
                    if (token == null) sorts = page.sorts;
                    if (page.author != null) author = page.author;
                    if (replace) {
                        selected = order;
                        source.clear();
                        top();
                    }
                    if (shorts) for (int i = 0; i < chips.length; i++) {
                        chips[i].setEnabled(i == 0 || sorts[i] != null);
                        chips[i].setAlpha(i == selected ? 1f : chips[i].isEnabled() ? .7f : .35f);
                        chips[i].setTypeface(i == selected ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
                        chips[i].setSelected(i == selected);
                    }
                    next = Objects.equals(token, page.next) ? null : page.next;
                    Set<String> seen = new HashSet<>();
                    for (Video v : source) seen.add(v.videoId);
                    for (ChannelClips.Clip clip : page.clips) {
                        if (!seen.add(clip.id)) continue;
                        Video v = Video.from(clip.id);
                        v.channelId = page.channel;
                        v.author = author != null ? author : host.channelLabel();
                        v.title = clip.title;
                        v.cardImageUrl = clip.thumbnail;
                        v.isShorts = shorts;
                        v.isUpcoming = clip.upcoming;
                        v.isLive = clip.live;
                        v.isLiveEnd = !shorts && !clip.upcoming && !clip.live;
                        v.badge = clip.duration;
                        String date = clip.scheduled > 0 ? DateFormat.getDateTimeInstance(DateFormat.MEDIUM,
                                DateFormat.SHORT).format(new Date(clip.scheduled)) : clip.date;
                        v.secondTitle = android.text.TextUtils.join(" · ", nonEmpty(clip.views, date));
                        source.add(v);
                    }
                    if (shorts) submit(source);
                    changed.run();
                }, error -> {
                    request = null;
                    if (discoveryRetry != null && source.isEmpty() && token == null) {
                        discoveryRetry.setVisibility(View.VISIBLE);
                    } else {
                        retryNative(() -> load(token, order, replace));
                    }
                });
    }

    private static List<String> nonEmpty(String... parts) {
        List<String> values = new ArrayList<>();
        for (String part : parts) if (part != null && !part.isEmpty()) values.add(part);
        return values;
    }

    private int dp(int n) { return Math.round(n * host.getResources().getDisplayMetrics().density); }
    private TextView label(int size) {
        TextView label = new TextView(host);
        label.setTextSize(size);
        label.setTextColor(host.getColor(R.color.mobile_color_on_surface));
        return label;
    }

    static final class Holder extends RecyclerView.ViewHolder {
        final LinearLayout row;
        Holder(LinearLayout row) { super(row); this.row = row; }
    }

    @Override public int getItemCount() { return visible.size(); }

    @Override public Holder onCreateViewHolder(ViewGroup parent, int type) {
        LinearLayout row = new LinearLayout(host);
        row.setLayoutParams(new RecyclerView.LayoutParams(-1, -2));
        return new Holder(row);
    }

    @Override public void onBindViewHolder(Holder holder, int position) {
        Video video = visible.get(position);
        LinearLayout row = holder.row;
        row.removeAllViews();
        row.setOnClickListener(v -> open.accept(video, visible));
        row.setOnLongClickListener(v -> { menu.accept(video); return true; });
        row.setContentDescription(video.getTitle());
        FrameLayout media = new FrameLayout(host) {
            @Override protected void onMeasure(int width, int height) {
                int w = MeasureSpec.getSize(width);
                super.onMeasure(width, MeasureSpec.makeMeasureSpec(shorts ? w * 16 / 9 : w * 9 / 16, MeasureSpec.EXACTLY));
            }
        };
        ImageView cover = new ImageView(host);
        media.addView(cover, -1, -1);
        Glide.with(cover).load(video.cardImageUrl).centerCrop().into(cover);
        ImageButton dots = new ImageButton(host);
        dots.setContentDescription(host.getString(R.string.mobile_more_options_for, video.getTitle()));
        dots.setImageResource(R.drawable.ic_mobile_more_vert);
        dots.setBackgroundColor(Color.TRANSPARENT);
        dots.setOnClickListener(v -> menu.accept(video));
        TextView badge = label(12);
        badge.setTextColor(Color.WHITE);
        badge.setBackgroundColor(video.isLive ? 0xffc40000 : 0xaa000000);
        badge.setPadding(dp(4), dp(2), dp(4), dp(2));
        CharSequence caption = shorts ? video.secondTitle : video.isUpcoming ? host.getString(R.string.channel_soon)
                : video.isLive ? host.getString(R.string.channel_live_now) : video.badge;
        if (!android.text.TextUtils.isEmpty(caption)) {
            badge.setText(caption);
            FrameLayout.LayoutParams corner = new FrameLayout.LayoutParams(-2, -2,
                    Gravity.BOTTOM | (shorts ? Gravity.START : Gravity.END));
            corner.setMargins(dp(5), 0, dp(5), dp(5));
            media.addView(badge, corner);
        }
        if (shorts) {
            dots.setColorFilter(Color.WHITE);
            dots.setBackgroundColor(0x44000000);
            media.addView(dots, new FrameLayout.LayoutParams(dp(40), dp(40), Gravity.TOP | Gravity.END));
            row.addView(media, -1, -2);
        } else {
            row.setPadding(dp(10), dp(6), 0, dp(6));
            row.addView(media, new LinearLayout.LayoutParams(0, -2, .47f));
            LinearLayout info = new LinearLayout(host);
            info.setPaddingRelative(dp(10), 0, 0, 0);
            info.setOrientation(LinearLayout.VERTICAL);
            TextView title = label(14);
            title.setMaxLines(3);
            title.setEllipsize(android.text.TextUtils.TruncateAt.END);
            title.setText(video.getTitle());
            info.addView(title);
            TextView meta = label(12);
            meta.setTextColor(host.getColor(R.color.mobile_color_on_surface_secondary));
            meta.setText(video.getSecondTitleFull());
            info.addView(meta);
            row.addView(info, new LinearLayout.LayoutParams(0, -2, .53f));
            row.addView(dots, dp(36), dp(44));
        }
    }
}
