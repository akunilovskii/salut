package com.newtube.mobile.ui.playback;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.tv.R;

import java.util.ArrayList;
import java.util.List;

public final class WatchChaptersRail extends LinearLayout {
    private final TextView mHeading;
    private final RecyclerView mList;
    private final Adapter mAdapter = new Adapter();
    private final List<Video> mChapters = new ArrayList<>();
    private int mActive = RecyclerView.NO_POSITION;
    private ChaptersSheet.Listener mSeek;

    public WatchChaptersRail(Context context, AttributeSet attrs) {
        super(context, attrs);
        setOrientation(VERTICAL);
        mHeading = label(context, 18, R.color.mobile_color_on_surface);
        mHeading.setTypeface(null, Typeface.BOLD);
        mHeading.setText(context.getString(R.string.chapters) + "  ›");
        mHeading.setContentDescription(context.getString(R.string.chapters));
        mHeading.setGravity(android.view.Gravity.CENTER_VERTICAL);
        mHeading.setMinHeight(dp(44));
        addView(mHeading, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        mList = new RecyclerView(context);
        mList.setLayoutManager(new LinearLayoutManager(context, RecyclerView.HORIZONTAL, false));
        mList.setAdapter(mAdapter);
        mList.setNestedScrollingEnabled(false);
        addView(mList, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
    }

    void setActions(Runnable openSheet, ChaptersSheet.Listener seek) {
        mHeading.setOnClickListener(view -> openSheet.run());
        mSeek = seek;
    }

    void setChapters(List<Video> chapters) {
        mChapters.clear();
        mChapters.addAll(chapters);
        mActive = RecyclerView.NO_POSITION;
        mAdapter.notifyDataSetChanged();
        setVisibility(mChapters.isEmpty() ? GONE : VISIBLE);
        if (!mChapters.isEmpty()) mList.scrollToPosition(0);
    }

    void setActive(int index) {
        if (index == mActive) return;
        int old = mActive;
        mActive = index;
        if (old >= 0 && old < mChapters.size()) mAdapter.notifyItemChanged(old);
        if (index >= 0 && index < mChapters.size()) mAdapter.notifyItemChanged(index);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private static TextView label(Context context, int size, int color) {
        TextView label = new TextView(context);
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, size);
        label.setTextColor(context.getColor(color));
        return label;
    }

    private GradientDrawable rounded(int color) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(dp(9));
        return drawable;
    }

    private final class Adapter extends RecyclerView.Adapter<Holder> {
        @Override public int getItemCount() { return mChapters.size(); }

        @NonNull @Override public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            Context context = parent.getContext();
            LinearLayout item = new LinearLayout(context);
            item.setOrientation(VERTICAL);
            RecyclerView.LayoutParams params = new RecyclerView.LayoutParams(dp(174), LayoutParams.WRAP_CONTENT);
            params.setMarginEnd(dp(8));
            item.setLayoutParams(params);
            item.setFocusable(true);

            ImageView frame = new ImageView(context);
            frame.setBackground(rounded(context.getColor(R.color.mobile_color_placeholder)));
            frame.setClipToOutline(true);
            frame.setScaleType(ImageView.ScaleType.CENTER_CROP);
            frame.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            item.addView(frame, new LayoutParams(LayoutParams.MATCH_PARENT, dp(99)));

            TextView time = label(context, 12, R.color.mobile_color_on_surface_secondary);
            LayoutParams timeParams = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
            timeParams.topMargin = dp(4);
            item.addView(time, timeParams);
            TextView title = label(context, 14, R.color.mobile_color_on_surface);
            title.setMaxLines(2);
            title.setEllipsize(TextUtils.TruncateAt.END);
            item.addView(title, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
            return new Holder(item, frame, time, title);
        }

        @Override public void onBindViewHolder(@NonNull Holder holder, int position) {
            Video chapter = mChapters.get(position);
            holder.title.setText(chapter.title);
            holder.time.setText(chapter.badge);
            boolean active = position == mActive;
            GradientDrawable stroke = rounded(Color.TRANSPARENT);
            stroke.setStroke(dp(2), holder.itemView.getContext().getColor(R.color.mobile_color_on_surface));
            holder.frame.setForeground(active ? stroke : null);
            holder.itemView.setSelected(active);
            holder.itemView.setOnClickListener(view -> {
                if (mSeek != null) mSeek.onChapterClicked(chapter);
            });
            Glide.with(holder.frame).load(chapter.cardImageUrl).centerCrop().into(holder.frame);
        }

        @Override public void onViewRecycled(@NonNull Holder holder) {
            Glide.with(holder.frame).clear(holder.frame);
        }
    }

    private static final class Holder extends RecyclerView.ViewHolder {
        final ImageView frame;
        final TextView time;
        final TextView title;

        Holder(View item, ImageView frame, TextView time, TextView title) {
            super(item);
            this.frame = frame;
            this.time = time;
            this.title = title;
        }
    }
}
