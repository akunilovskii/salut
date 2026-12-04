package com.newtube.mobile.ui.channel;

import android.content.res.Configuration;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.ImageButton;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.ConcatAdapter;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.liskovsoft.mediaserviceinterfaces.ContentService;
import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.VideoGroup;
import com.liskovsoft.smartyoutubetv2.common.misc.MediaServiceManager;
import com.liskovsoft.smartyoutubetv2.common.utils.LoadFailure;
import com.liskovsoft.smartyoutubetv2.tv.R;
import com.liskovsoft.youtubeapi.service.YouTubeServiceManager;
import com.newtube.mobile.ui.browse.VideoCardAdapter;
import com.newtube.mobile.ui.browse.WatchLaterQuickAdd;
import com.newtube.mobile.ui.common.FeedCardSpacing;
import com.newtube.mobile.ui.common.FeedThumbnailPreloader;
import com.newtube.mobile.ui.common.MobileGrid;
import com.newtube.mobile.ui.common.ShortsFilter;
import com.newtube.mobile.ui.playback.MiniPlayerListInset;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;

import io.reactivex.rxjava3.core.Observable;
import io.reactivex.rxjava3.disposables.Disposable;

final class ChannelVideoSearch {
    private static final int DEBOUNCE_MS = 300;
    private static final int PREFETCH_ITEMS = 6;

    private final MobileChannelActivity mActivity;
    private final Supplier<String> mChannelId;
    private final ContentService mService = YouTubeServiceManager.instance().getContentService();
    private final MediaServiceManager mAccounts = MediaServiceManager.instance();
    private final MediaServiceManager.AccountChangeListener mAccountListener;
    private final View mContent;
    private final View mResults;
    private final View mTitle;
    private final View mProgress;
    private final EditText mInput;
    private final ImageButton mButton;
    private final RecyclerView mGrid;
    private final GridLayoutManager mLayout;
    private final VideoCardAdapter mAdapter;
    private final PageLoadState mLoadState;
    private final LoadMoreFailureAdapter mFooter;
    private final Runnable mSearch = () -> loadPage(null);
    private final List<Video> mVideos = new ArrayList<>();
    private final Set<String> mVideoIds = new HashSet<>();
    private final Set<String> mLoadedPageKeys = new HashSet<>();
    private String mOpenChannelId;
    private String mQuery = "";
    private Disposable mRequest;
    private MediaGroup mNextPage;
    private boolean mLoading;
    private boolean mPageFailed;

    ChannelVideoSearch(MobileChannelActivity activity, Supplier<String> channelId,
                       VideoCardAdapter.OnVideoClickListener click,
                       VideoCardAdapter.OnVideoLongClickListener longClick) {
        mActivity = activity;
        mChannelId = channelId;
        mContent = activity.findViewById(R.id.mobile_channel_content);
        mResults = activity.findViewById(R.id.mobile_channel_search_results);
        mTitle = activity.findViewById(R.id.mobile_channel_title);
        mProgress = activity.findViewById(R.id.mobile_channel_search_progress);
        mInput = activity.findViewById(R.id.mobile_channel_search_input);
        mButton = activity.findViewById(R.id.mobile_channel_search_button);
        mGrid = activity.findViewById(R.id.mobile_channel_search_grid);
        mLoadState = new PageLoadState(mResults.findViewById(R.id.mobile_channel_search_load_state), mSearch);
        mFooter = new LoadMoreFailureAdapter(() -> loadPage(mNextPage));
        mAdapter = new VideoCardAdapter(click, longClick);
        mAdapter.setWatchLaterAction(new WatchLaterQuickAdd(activity)::add);
        mLayout = new GridLayoutManager(activity, MobileGrid.computeSpanCount(activity));
        mLayout.setSpanSizeLookup(new GridLayoutManager.SpanSizeLookup() {
            @Override
            public int getSpanSize(int position) {
                return position >= mAdapter.getItemCount() ? mLayout.getSpanCount() : 1;
            }
        });
        mGrid.setLayoutManager(mLayout);
        mGrid.setAdapter(new ConcatAdapter(mAdapter, mFooter));
        FeedCardSpacing.attach(mGrid);
        FeedThumbnailPreloader.attach(mGrid, mAdapter);
        MiniPlayerListInset.attach(activity.findViewById(R.id.mobile_mini_player), mGrid);
        mGrid.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(@NonNull RecyclerView recyclerView, int dx, int dy) {
                if (dy > 0 && mLayout.findLastVisibleItemPosition() >= mAdapter.getItemCount() - PREFETCH_ITEMS) {
                    maybeLoadMore();
                }
            }
        });
        mButton.setOnClickListener(v -> {
            if (!close()) open();
        });
        mInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) { }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                if (mOpenChannelId != null) updateQuery(s.toString().trim());
            }

            @Override
            public void afterTextChanged(Editable s) { }
        });
        mInput.setOnEditorActionListener((view, action, event) -> {
            if (action != EditorInfo.IME_ACTION_SEARCH) return false;
            hideKeyboard();
            if (mProgress.getVisibility() == View.VISIBLE && !mLoading) {
                mInput.removeCallbacks(mSearch);
                mSearch.run();
            }
            return true;
        });
        mAccountListener = account -> activity.runOnUiThread(this::close);
        mAccounts.addAccountListener(mAccountListener);
    }

    private void open() {
        String channelId = mChannelId.get();
        if (channelId == null || !(channelId.startsWith("UC") || channelId.startsWith("@"))) return;
        mOpenChannelId = channelId;
        mContent.setVisibility(View.INVISIBLE);
        mResults.setVisibility(View.VISIBLE);
        mTitle.setVisibility(View.GONE);
        mInput.setVisibility(View.VISIBLE);
        mButton.setImageResource(R.drawable.ic_sheet_close);
        mButton.setContentDescription(mActivity.getString(R.string.mobile_channel_search_close));
        mInput.requestFocus();
        InputMethodManager keyboard = mActivity.getSystemService(InputMethodManager.class);
        mInput.post(() -> {
            if (mInput.hasFocus()) keyboard.showSoftInput(mInput, InputMethodManager.SHOW_IMPLICIT);
        });
    }

    boolean close() {
        if (mOpenChannelId == null) return false;
        mOpenChannelId = null;
        updateQuery("");
        hideKeyboard();
        mInput.clearFocus();
        mInput.setText("");
        mInput.setVisibility(View.GONE);
        mTitle.setVisibility(View.VISIBLE);
        mResults.setVisibility(View.GONE);
        mContent.setVisibility(View.VISIBLE);
        mButton.setImageResource(R.drawable.ic_mobile_search);
        mButton.setContentDescription(mActivity.getString(R.string.mobile_channel_search));
        return true;
    }

    void hideKeyboard() {
        mActivity.getSystemService(InputMethodManager.class)
                .hideSoftInputFromWindow(mInput.getWindowToken(), 0);
    }

    void updateLayout(Configuration config) {
        mLayout.setSpanCount(MobileGrid.computeSpanCount(config));
        mGrid.invalidateItemDecorations();
    }

    List<Video> getVideos() {
        return mAdapter.getCurrentList();
    }

    void destroy() {
        mAccounts.removeAccountListener(mAccountListener);
        cancelRequest();
    }

    private void cancelRequest() {
        mInput.removeCallbacks(mSearch);
        if (mRequest != null) mRequest.dispose();
        mLoading = false;
    }

    private void updateQuery(String query) {
        if (mQuery.equals(query)) return;
        cancelRequest();
        mQuery = query;
        mNextPage = null;
        mVideos.clear();
        mVideoIds.clear();
        mLoadedPageKeys.clear();
        mPageFailed = false;
        mAdapter.submitList(null);
        mGrid.scrollToPosition(0);
        mFooter.setFailed(false);
        mLoadState.hide();
        mProgress.setVisibility(query.isEmpty() ? View.GONE : View.VISIBLE);
        if (!query.isEmpty()) mInput.postDelayed(mSearch, DEBOUNCE_MS);
    }

    private void maybeLoadMore() {
        if (mNextPage != null && !mPageFailed) loadPage(mNextPage);
    }

    private void loadPage(MediaGroup previous) {
        if (mOpenChannelId == null || mQuery.isEmpty() || mLoading) return;
        mLoading = true;
        mPageFailed = false;
        mLoadState.hide();
        mFooter.setFailed(false);
        if (mVideos.isEmpty()) mProgress.setVisibility(View.VISIBLE);
        Observable<MediaGroup> source = previous == null
                ? mService.getChannelVideoSearchObserve(mOpenChannelId, mQuery)
                : mService.continueGroupObserve(previous);
        mRequest = source.subscribe(group -> showPage(previous, group), error -> {
            mLoading = false;
            mPageFailed = true;
            mProgress.setVisibility(View.GONE);
            if (previous == null) mLoadState.show(LoadFailure.classify(mActivity, error));
            else mFooter.setFailed(true);
        });
    }

    private void showPage(MediaGroup previous, MediaGroup group) {
        if (previous != null) mLoadedPageKeys.add(previous.getNextPageKey());
        String key = group.getNextPageKey();
        mNextPage = key != null && !mLoadedPageKeys.contains(key) ? group : null;
        List<Video> videos = ShortsFilter.withoutShorts(VideoGroup.from(group).getVideos());
        for (Video video : videos) {
            if (mVideoIds.add(video.videoId)) mVideos.add(video);
        }
        mLoading = false;
        mProgress.setVisibility(View.GONE);
        if (mVideos.isEmpty() && mNextPage == null) mLoadState.show(LoadFailure.EMPTY);
        mAdapter.submitList(new ArrayList<>(mVideos), () -> mGrid.post(() -> {
            if (!mGrid.canScrollVertically(1)) maybeLoadMore();
        }));
    }
}
