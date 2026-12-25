package com.newtube.mobile.ui.posts;

import android.view.View;
import android.view.ViewGroup;
import android.widget.*;
import androidx.recyclerview.widget.RecyclerView;
import com.bumptech.glide.Glide;
import com.liskovsoft.smartyoutubetv2.tv.R;
import com.liskovsoft.youtubeapi.browse.v2.ChannelPosts.Post;
import com.liskovsoft.youtubeapi.service.YouTubeSignInService;
import java.util.List;
import java.util.function.Consumer;

public final class PostAdapter extends RecyclerView.Adapter<PostAdapter.Card> {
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
        card.box.removeAllViews();
        if (position == posts.size()) {
            TextView label = card.label(card.box.getContext().getString(status), 16);
            if (status == R.string.posts_retry) label.setOnClickListener(v -> more.run());
            if (status == R.string.posts_more) label.post(more);
            return;
        }
        Post p = posts.get(position);
        TextView author = card.label((p.author == null ? "" : p.author) +
                (p.date == null ? "" : "  ·  " + p.date), 15);
        if (p.avatar != null) {
            LinearLayout header = new LinearLayout(card.box.getContext());
            header.setGravity(android.view.Gravity.CENTER_VERTICAL);
            ImageView avatar = new ImageView(header.getContext());
            header.addView(avatar, card.pad * 2, card.pad * 2);
            Glide.with(avatar).load(p.avatar).circleCrop().into(avatar);
            card.box.removeView(author);
            author.setPaddingRelative(card.pad, 0, 0, 0);
            header.addView(author);
            card.box.addView(header);
        }
        author.setTypeface(null, android.graphics.Typeface.BOLD);
        if (p.body != null) card.label(p.body, 16);
        for (String url : p.images) card.picture(url);
        if (p.videoId != null) {
            if (p.preview != null) card.picture(p.preview).setOnClickListener(v -> play.accept(p));
            card.label("▶  " + (p.videoTitle == null ? p.videoId : p.videoTitle), 16)
                    .setOnClickListener(v -> play.accept(p));
        }
        for (String choice : p.choices) card.label("○  " + choice, 16);
        card.label("♡  " + (p.likes == null ? "" : p.likes) + "      " +
                card.box.getContext().getString(R.string.posts_comments) +
                (p.comments == null ? "" : "  " + p.comments), 14);
        card.label(card.box.getContext().getString(YouTubeSignInService.instance().isSigned()
                ? R.string.posts_read_only : R.string.posts_login), 13);
    }

    static final class Card extends RecyclerView.ViewHolder {
        final LinearLayout box;
        final int pad;

        Card(LinearLayout view) {
            super(view);
            box = view;
            pad = Math.round(16 * view.getResources().getDisplayMetrics().density);
            box.setOrientation(LinearLayout.VERTICAL);
            box.setLayoutParams(new RecyclerView.LayoutParams(-1, -2));
            box.setPadding(pad, pad, pad, pad);
        }

        TextView label(String value, int size) {
            TextView text = new TextView(box.getContext());
            text.setTextSize(size);
            text.setText(value);
            text.setPadding(0, pad / 3, 0, pad / 3);
            box.addView(text);
            return text;
        }

        View picture(String url) {
            ImageView image = new ImageView(box.getContext());
            image.setAdjustViewBounds(true);
            image.setMaxHeight(32 * pad);
            image.setMinimumHeight(8 * pad);
            box.addView(image, -1, -2);
            Glide.with(image).load(url).fitCenter().into(image);
            return image;
        }
    }
}
