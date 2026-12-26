package com.newtube.mobile.ui.posts;

import android.graphics.Typeface;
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
        card.header(p);
        if (p.body != null) {
            TextView body = card.text(p.body, 15, false);
            body.setLineSpacing(card.dp(2), 1);
            card.append(body, 10);
        }
        for (String url : p.images) card.picture(url);
        if (p.videoId != null) {
            View.OnClickListener open = v -> play.accept(p);
            if (p.preview != null) card.picture(p.preview).setOnClickListener(open);
            TextView title = card.text(p.videoTitle == null ? p.videoId : p.videoTitle, 15, false);
            title.setTypeface(Typeface.DEFAULT_BOLD);
            card.icon(title, R.drawable.ic_mini_play);
            title.setOnClickListener(open);
            title.setMinimumHeight(card.dp(48));
            card.append(title, 0);
        }
        for (String choice : p.choices) {
            TextView option = card.text(choice, 14, false);
            option.setBackground(card.rounded(true));
            option.setPadding(card.dp(14), card.dp(10), card.dp(14), card.dp(10));
            card.append(option, 8);
        }
        card.footer(p);
    }

    static final class Card extends RecyclerView.ViewHolder {
        final LinearLayout box;
        final int primary, secondary, divider;

        Card(LinearLayout view) {
            super(view);
            box = view;
            primary = view.getContext().getColor(R.color.mobile_color_on_surface);
            secondary = view.getContext().getColor(R.color.mobile_color_on_surface_secondary);
            divider = view.getContext().getColor(R.color.mobile_color_divider);
            box.setOrientation(LinearLayout.VERTICAL);
            box.setLayoutParams(new RecyclerView.LayoutParams(-1, -2));
            box.setPadding(dp(16), dp(16), dp(16), 0);
        }

        int dp(int value) {
            return Math.round(value * box.getResources().getDisplayMetrics().density);
        }

        void append(View child, int gap) {
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
            params.topMargin = dp(gap);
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

        void header(Post post) {
            LinearLayout header = new LinearLayout(box.getContext());
            header.setGravity(Gravity.CENTER_VERTICAL);
            if (post.avatar != null) {
                ImageView avatar = new ImageView(box.getContext());
                header.addView(avatar, dp(36), dp(36));
                Glide.with(avatar).load(post.avatar).circleCrop().into(avatar);
            }
            LinearLayout info = new LinearLayout(box.getContext());
            info.setOrientation(LinearLayout.VERTICAL);
            if (post.avatar != null) info.setPaddingRelative(dp(12), 0, 0, 0);
            if (post.author != null) {
                TextView author = text(post.author, 14, false);
                author.setTypeface(Typeface.DEFAULT_BOLD);
                info.addView(author);
            }
            if (post.date != null) info.addView(text(post.date, 12, true));
            header.addView(info);
            append(header, 0);
        }

        GradientDrawable rounded(boolean border) {
            GradientDrawable shape = new GradientDrawable();
            shape.setCornerRadius(dp(12));
            shape.setColor(box.getContext().getColor(R.color.mobile_color_surface));
            if (border) shape.setStroke(dp(1), divider);
            return shape;
        }

        View picture(String url) {
            ImageView image = new ImageView(box.getContext());
            image.setBackground(rounded(false));
            image.setClipToOutline(true);
            image.setAdjustViewBounds(true);
            image.setMaxHeight(dp(512));
            image.setMinimumHeight(dp(128));
            append(image, 10);
            Glide.with(image).load(url).fitCenter().into(image);
            return image;
        }

        void icon(TextView label, int resource) {
            Drawable icon = box.getContext().getDrawable(resource).mutate();
            icon.setTint(label.getCurrentTextColor());
            icon.setBounds(0, 0, dp(20), dp(20));
            label.setCompoundDrawablesRelative(icon, null, null, null);
            label.setCompoundDrawablePadding(dp(6));
        }

        void footer(Post post) {
            LinearLayout counts = new LinearLayout(box.getContext());
            counts.setGravity(Gravity.CENTER_VERTICAL);
            if (post.likes != null) {
                TextView likes = text(post.likes, 13, false);
                likes.setContentDescription(box.getResources().getString(R.string.mobile_watch_likes_count, post.likes));
                icon(likes, R.drawable.ic_watch_thumb_up_outline);
                likes.setPaddingRelative(0, 0, dp(24), 0);
                counts.addView(likes);
            }
            String caption = box.getResources().getString(R.string.posts_comments);
            TextView comments = text(post.comments == null ? caption : post.comments, 13, false);
            if (post.comments != null) comments.setContentDescription(caption + " " + post.comments);
            icon(comments, R.drawable.ic_watch_comment);
            counts.addView(comments);
            append(counts, 14);
            int notice = YouTubeSignInService.instance().isSigned()
                    ? R.string.posts_read_only : R.string.posts_login;
            append(text(box.getResources().getString(notice), 12, true), 6);
            View line = new View(box.getContext());
            line.setBackgroundColor(divider);
            line.setMinimumHeight(dp(1));
            append(line, 14);
        }
    }
}
