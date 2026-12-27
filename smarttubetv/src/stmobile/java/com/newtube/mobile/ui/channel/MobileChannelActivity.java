package com.newtube.mobile.ui.channel;

import com.liskovsoft.smartyoutubetv2.common.misc.AppAction;
import com.newtube.mobile.ui.common.MobileSnackbar;
import com.newtube.mobile.ui.playback.SourcePlaybackLaunch;
import android.content.res.Configuration;
import android.os.Bundle;
import android.view.View;
import android.widget.ImageButton;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.ConcatAdapter;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;

import com.google.android.material.tabs.TabLayout;
import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup;
import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.VideoGroup;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.ChannelPresenter;
import com.liskovsoft.smartyoutubetv2.common.app.views.ChannelView;
import com.liskovsoft.smartyoutubetv2.common.utils.LoadFailure;
import com.liskovsoft.smartyoutubetv2.tv.R;
import com.newtube.mobile.ui.browse.VideoCardAdapter;
import com.newtube.mobile.ui.browse.WatchLaterQuickAdd;
import com.newtube.mobile.ui.common.FilteredPageTopUp;
import com.newtube.mobile.ui.common.MobileActivity;
import com.newtube.mobile.ui.common.ShortsFilter;
import com.newtube.mobile.ui.playback.MiniPlayerBridge;
import com.newtube.mobile.ui.playback.MobileMiniPlayerController;

import com.liskovsoft.youtubeapi.service.YouTubeServiceManager;
import io.reactivex.rxjava3.disposables.CompositeDisposable;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Touch Channel page (Wave 4a; tabbed 2026-07-09).
 *
 * <p>The touch replacement for the Leanback {@code ChannelFragment}/{@code ChannelActivity}.
 * Incoming shelves keep their own continuation keys. The phone groups their cards into
 * a fixed set of native tabs, independent of shelf names and delivery order.</p>
 *
 * <p>Drives the unchanged {@link ChannelPresenter} via the standard MVP seam. Routing is
 * fully natural: tapping a plain video plays it ({@code MobilePlaybackActivity}); tapping a
 * playlist/sub-channel item opens {@code MobileChannelUploadsActivity}/this screen again
 * (via {@code VideoActionPresenter.apply()}); long-press/⋮ shows the context menu through
 * the Wave-3 {@code MobileAppDialogActivity}.</p>
 */
public class MobileChannelActivity extends MobileActivity
        implements ChannelView, MiniPlayerBridge.MiniHost {
    private static final int SCROLL_END_THRESHOLD_ITEMS = 6;

    /** One visible tab. */
    private static final class Section {
        final int id;
        String title;
        final List<Video> videos = new ArrayList<>();
        /** NEWTUBE(shorts): pages this tab fetches itself when its dropped Shorts left it short. */
        final FilteredPageTopUp topUp = new FilteredPageTopUp();
        /**
         * NEWTUBE(shorts): the group this tab pages - its last video (a Short, maybe) is the anchor
         * for the next page, so a tab whose cards were all Shorts can still continue.
         */
        VideoGroup group;

        Section(int id, String title) {
            this.id = id;
            this.title = title;
        }
    }

    private ChannelPresenter mPresenter;
    private String mHeaderChannelId;

    private void bindChannelHeader(String id) {
        mHeaderChannelId = id;
        mHeader.bindChannel(mPresenter.getChannel(), id, mTitleView.getText());
    }
    private ChannelHeaderController mHeader;
    private ChannelVideoSearch mChannelSearch;

    private RecyclerView mGrid;
    private GridLayoutManager mLayoutManager;
    private VideoCardAdapter mAdapter;
    private TabLayout mTabs;
    private ChannelPostsFeed mPosts;
    private ChannelShelf mShorts, mStreams;
    private ProgressBar mProgressBar;
    private TextView mTitleView;
    /** The header holds a real channel name (from the card, or from the loaded videos). */
    private boolean mTitleFromCard;
    private ImageButton mBackButton;
    private MobileMiniPlayerController mMiniPlayer;
    private boolean mAnimateMiniFromPlayer;
    private SwipeRefreshLayout mSwipe;
    /** First page failed / came back empty (see {@link #showLoadFailure}). */
    private PageLoadState mLoadState;
    /** "Couldn't load more" row under the section whose next page failed. */
    private LoadMoreFailureAdapter mLoadMoreFooter;
    /** Section whose next page failed; its scroll-end paging is suspended until Try again. */
    private int mLoadMoreFailedSectionId = -1;
    /** Section the last next-page request was made for (a failure is reported without it). */
    private int mPagingSectionId = -1;
    /** Pull-to-refresh: re-select this tab when a section with this title comes back. */
    private String mRestoreSectionTitle;

    private final Map<Integer, ChannelTabs.Row> mRows = new LinkedHashMap<>();
    private boolean mPickedTab;
    private int mChannelGeneration;
    private final CompositeDisposable mTabRequests = new CompositeDisposable();
    private final java.util.Set<String> mRequestedDestinations = new java.util.HashSet<>();
    /** Sections in display order. */
    private final Map<Integer, Section> mSections = new LinkedHashMap<>();
    /** NEWTUBE(shorts): sections arrived but filtering left nothing of them (#63). */
    private boolean mFilteredEmpty;
    /** Stable tab id of the section shown in the grid (its tab is selected). */
    private int mActiveSectionId = -1;
    private int mLastPaginationTriggerCount = -1;
    /** Guards against the tab-selected listener reacting to programmatic tab sync. */
    private boolean mSuppressTabCallback;
    /** NEWTUBE(shorts): onDestroy has begun - the presenter's teardown must not page on. */
    private boolean mTornDown;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        AppAction.CHANNEL.record();

        setContentView(R.layout.activity_mobile_channel);

        registerBackHandler(this::handleBack);

        bindViews();
        mMiniPlayer = new MobileMiniPlayerController(this);
        mAnimateMiniFromPlayer = MiniPlayerBridge.completePendingNavigation();
        if (mAnimateMiniFromPlayer) {
            // The live card supplies the spatial transition from the watch page; suppress the
            // channel window's generic alpha so the two motions do not stack.
            overridePendingTransition(0, 0);
        }
        setupGrid();
        setupTabs();
        setupSwipeRefresh();

        mBackButton.setOnClickListener(v -> getOnBackPressedDispatcher().onBackPressed());

        mPresenter = ChannelPresenter.instance(this);
        mChannelSearch = new ChannelVideoSearch(this, mPresenter::getOpenedChannelId,
                this::onSearchVideoClicked, this::onVideoLongClicked);

        applyChannelTitle();

        mHeader = new ChannelHeaderController(this, findViewById(R.id.mobile_channel_header));
        bindChannelHeader(mPresenter.getOpenedChannelId());
        com.google.android.material.appbar.AppBarLayout appBar = findViewById(R.id.mobile_channel_appbar);
        ChannelTitleFade.bind(mTitleView, appBar);

        RecyclerView posts = findViewById(R.id.channel_posts_list);
        com.newtube.mobile.ui.playback.MiniPlayerListInset.attach(findViewById(R.id.mobile_mini_player), posts);
        mPosts = new ChannelPostsFeed(posts, findViewById(R.id.channel_posts_retry), this::rebuildTabs, post -> {
            Video video = new Video();
            video.videoId = post.videoId;
            video.title = post.videoTitle;
            SourcePlaybackLaunch.prepare(video, java.util.Collections.singletonList(video));
            mPresenter.onVideoItemClicked(video);
        });
        mShorts = new ChannelShelf(this, true, posts, () -> regroup(null, 0), () -> { },
                (video, videos) -> {
                    SourcePlaybackLaunch.prepareShorts(video, videos);
                    com.liskovsoft.smartyoutubetv2.common.app.presenters.PlaybackPresenter.instance(this).openVideo(video);
                }, this::onVideoLongClicked);
        mStreams = new ChannelShelf(this, false, posts, () -> regroup(null, 0), () -> {
            if (mActiveSectionId == ChannelTabs.STREAMS && mPagingSectionId != ChannelTabs.STREAMS
                    && mLoadMoreFailedSectionId != ChannelTabs.STREAMS
                    && hasMore(anchorOf(mSections.get(ChannelTabs.STREAMS)))) retryLoadMore();
        }, (video, videos) -> {
            SourcePlaybackLaunch.prepare(video, videos);
            mPresenter.onVideoItemClicked(video);
        }, this::onVideoLongClicked);
        mPresenter.setView(this);
        mPresenter.onViewInitialized();
    }

    /**
     * Prefer the channel/author name (e.g. "Ibai") over the source item's own title (which, when
     * a channel is opened from a video, is that video's title). Mirrors the TV ChannelFragment
     * header (Helpers.firstNonNull(author, title)). NEWTUBE: a channel opened from a link has no
     * card; keep the default header until {@link #update} names it from the loaded videos.
     */
    private void applyChannelTitle() {
        Video channel = mPresenter != null ? mPresenter.getChannel() : null;
        String name = channel != null ? Helpers.firstNonNull(channel.getAuthor(), channel.getTitle()) : null;
        mTitleFromCard = name != null;
        mTitleView.setText(name != null ? name : getString(R.string.header_channels));
    }

    /** NEWTUBE: name a link-opened channel once its first videos arrive. */
    private void maybeNameFromVideos(@Nullable List<Video> videos) {
        if (mTitleFromCard || videos == null) {
            return;
        }
        List<String> authors = new ArrayList<>();
        for (Video video : videos) {
            if (video != null) {
                authors.add(video.getAuthor());
            }
        }
        String name = ChannelTitle.fromAuthors(authors);
        if (name != null) {
            mTitleFromCard = true;
            mTitleView.setText(name);
        }
    }

    private void bindViews() {
        mGrid = findViewById(R.id.mobile_channel_grid);
        // NEWTUBE(mini-inset): the last row can scroll clear of the docked mini-player card.
        com.newtube.mobile.ui.playback.MiniPlayerListInset.attach(findViewById(R.id.mobile_mini_player), mGrid);
        mTabs = findViewById(R.id.mobile_channel_tabs);
        mProgressBar = findViewById(R.id.mobile_channel_progress);
        mTitleView = findViewById(R.id.mobile_channel_title);
        mBackButton = findViewById(R.id.mobile_channel_back);
        mSwipe = findViewById(R.id.mobile_channel_swipe);
        mLoadState = new PageLoadState(findViewById(R.id.mobile_page_load_state), this::retryFirstPage);
    }

    private void setupGrid() {
        mLayoutManager = new GridLayoutManager(this, computeSpanCount());
        mAdapter = new VideoCardAdapter(this::onVideoClicked, this::onVideoLongClicked);
        mAdapter.setWatchLaterAction(new WatchLaterQuickAdd(this)::add);
        mLoadMoreFooter = new LoadMoreFailureAdapter(this::retryLoadMore);

        // Channel rows (rare here) span the whole grid width in multi-column layouts, and so does
        // the "Couldn't load more" row after the cards.
        mLayoutManager.setSpanSizeLookup(new GridLayoutManager.SpanSizeLookup() {
            @Override
            public int getSpanSize(int position) {
                return position >= mAdapter.getItemCount() || mAdapter.isFullSpan(position)
                        ? mLayoutManager.getSpanCount() : 1;
            }
        });

        mGrid.setHasFixedSize(true);
        mGrid.setItemViewCacheSize(8);
        mGrid.setLayoutManager(mLayoutManager);
        com.newtube.mobile.ui.common.FeedCardSpacing.attach(mGrid);
        // Cards first, so grid positions below the footer are card positions.
        mGrid.setAdapter(new ConcatAdapter(mAdapter, mLoadMoreFooter));
        // Next cards' thumbnails decoded before they scroll in (no grey card + fade on a fling).
        com.newtube.mobile.ui.common.FeedThumbnailPreloader.attach(mGrid, mAdapter);
        mGrid.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(@NonNull RecyclerView recyclerView, int dx, int dy) {
                // dy == 0: a layout pass changed the visible range, not the user.
                maybeTriggerPagination(dy != 0);
            }
        });
    }

    private void setupTabs() {
        mTabs.addOnTabSelectedListener(new TabLayout.OnTabSelectedListener() {
            @Override
            public void onTabSelected(TabLayout.Tab tab) {
                if (mSuppressTabCallback) return;
                boolean posts = tab.getTag() == mPosts;
                mPresenter.setPostsSelected(posts);
                mPosts.select(posts);
                if (posts) showSurface();
                if (posts || !(tab.getTag() instanceof Integer)) {
                    return;
                }
                mPickedTab = true;
                mActiveSectionId = (Integer) tab.getTag();
                mRestoreSectionTitle = null; // the user picked a tab; a refresh must not undo it
                showActiveSection(true);
                Section picked = mSections.get(mActiveSectionId);
                if (picked != null) {
                    picked.topUp.onUserAction(); // NEWTUBE(shorts)
                    picked.topUp.onShown();
                    topUpActiveIfShort();
                }
            }

            @Override
            public void onTabUnselected(TabLayout.Tab tab) { }

            @Override
            public void onTabReselected(TabLayout.Tab tab) {
                if (mSuppressTabCallback) return;
                mPickedTab = true;
                mRestoreSectionTitle = null;
                if (mPosts.selected()) {
                    ((RecyclerView) findViewById(R.id.channel_posts_list)).scrollToPosition(0);
                    return;
                }
                if (mActiveSectionId == ChannelTabs.SHORTS) mShorts.top();
                else if (mActiveSectionId == ChannelTabs.STREAMS) mStreams.top();
                else mGrid.scrollToPosition(0);
            }
        });
    }

    String channelLabel() {
        return mTitleView.getText().toString();
    }

    private void onVideoClicked(Video video) {
        if (mPresenter != null) {
            SourcePlaybackLaunch.prepare(video, mAdapter.getCurrentList());
            mPresenter.onVideoItemClicked(video);
        }
    }

    private void onSearchVideoClicked(Video video) {
        mChannelSearch.hideKeyboard();
        SourcePlaybackLaunch.prepare(video, mChannelSearch.getVideos());
        mPresenter.onVideoItemClicked(video);
    }

    private boolean onVideoLongClicked(Video video) {
        if (mPresenter == null) {
            return false;
        }

        mPresenter.onVideoItemLongClicked(video);
        return true;
    }

    private void setupSwipeRefresh() {
        mSwipe.setColorSchemeColors(getResources().getColor(R.color.mobile_color_on_surface));
        mSwipe.setProgressBackgroundColorSchemeColor(com.newtube.mobile.ui.common.ThemeMode.color(this, R.attr.newtubeColorSurface));
        mSwipe.setOnRefreshListener(() -> {
            if (mHeader != null) mHeader.refresh();
            boolean hasContent = hasContent();
            Section active = mSections.get(mActiveSectionId);
            // The refresh rebuilds the tabs; land back on the one being read.
            mRestoreSectionTitle = hasContent && active != null ? active.title : null;

            if (mPresenter == null || !mPresenter.reload(hasContent)) {
                mSwipe.setRefreshing(false);
            }
        });
    }

    /** Failure state's Try again: the same first load, from a blank page. */
    private void retryFirstPage() {
        if (mPresenter != null) {
            mPresenter.reload(false);
        }
    }

    /** Footer's Try again: re-ask for the page that failed (its continuation key is unchanged). */
    private void retryLoadMore() {
        mLoadMoreFailedSectionId = -1;
        syncLoadMoreFooter();

        Section active = mSections.get(mActiveSectionId);
        Video anchor = active != null ? anchorOf(active) : null;
        if (anchor == null || mPresenter == null) {
            return;
        }

        mPagingSectionId = active.id;
        mLastPaginationTriggerCount = mAdapter.getItemCount();
        mPresenter.onScrollEnd(anchor);
    }

    /** The footer belongs to the section whose page failed; other tabs page normally. */
    private void syncLoadMoreFooter() {
        mLoadMoreFooter.setFailed(mLoadMoreFailedSectionId != -1 && mLoadMoreFailedSectionId == mActiveSectionId);
    }

    private boolean hasContent() {
        for (Section section : mSections.values()) {
            if (!section.videos.isEmpty()) {
                return true;
            }
        }

        return false;
    }

    private void hideLoadState() {
        mLoadState.hide();
        mGrid.setVisibility(View.VISIBLE);
    }

    private void maybeTriggerPagination(boolean userScroll) {
        Section active = mSections.get(mActiveSectionId);
        Video anchor = active != null ? anchorOf(active) : null;
        if (active == null || active.videos.isEmpty() || anchor == null || mPresenter == null) {
            return;
        }

        // Its next page failed: wait for Try again instead of re-firing on every scroll frame.
        if (mLoadMoreFailedSectionId == active.id) {
            return;
        }

        int lastVisible = mLayoutManager.findLastVisibleItemPosition();
        int itemCount = mAdapter.getItemCount();

        if (lastVisible == RecyclerView.NO_POSITION || itemCount == 0) {
            return;
        }

        if (lastVisible >= itemCount - SCROLL_END_THRESHOLD_ITEMS && itemCount != mLastPaginationTriggerCount) {
            if (userScroll) {
                active.topUp.onUserAction(); // NEWTUBE(shorts): the user asked for more
            } else if (!active.topUp.takeAutomatic(hasMore(anchor))) {
                return; // a layout pass, not the user: only within the top-up budget
            }
            mLastPaginationTriggerCount = itemCount;
            mPagingSectionId = active.id;
            // Continues the ACTIVE section; the continuation arrives as an ACTION_APPEND
            // VideoGroup with the same id and merges back into it.
            mPresenter.onScrollEnd(anchor);
        }
    }

    /** The video the section's next page continues from: the last of its group, Shorts included. */
    private static Video anchorOf(Section section) {
        List<Video> raw = section != null && section.group != null ? section.group.getVideos() : null;
        if (raw != null && !raw.isEmpty()) {
            return raw.get(raw.size() - 1);
        }
        return null;
    }

    private static boolean hasMore(Video anchor) {
        return anchor != null && anchor.getGroup() != null && anchor.getGroup().getNextPageKey() != null;
    }

    /**
     * NEWTUBE(shorts): with its Shorts dropped the tab on screen may be too short to scroll, and
     * then nothing would ever ask for its next page: fetch it now, within the tab's
     * {@link FilteredPageTopUp} budget - only right after one of its pages landed (not after a
     * cancel or a failure) or when its tab is picked. Returns whether a page was asked for.
     */
    private boolean topUpActiveIfShort() {
        Section active = mSections.get(mActiveSectionId);
        Video anchor = active != null ? anchorOf(active) : null;
        if (active == null || anchor == null || mPresenter == null || mTornDown || isFinishing()
                || isDestroyed() || mLoadMoreFailedSectionId == active.id) {
            return false;
        }
        if (!active.topUp.take(active.videos.size(), hasMore(anchor))) {
            return false;
        }
        mPagingSectionId = active.id;
        com.liskovsoft.smartyoutubetv2.common.misc.NetPath.log("channel-topup section=" + active.id
                + " page=" + active.topUp.pages() + " items=" + active.videos.size());
        mPresenter.onScrollEnd(anchor);
        return true;
    }

    private int computeSpanCount() {
        return com.newtube.mobile.ui.common.MobileGrid.computeSpanCount(this);
    }

    /** Keep selection stable when an earlier tab arrives late. */
    private void rebuildTabs() {
        mSuppressTabCallback = true;

        // Update existing views in place.
        int index = 0;
        for (Section section : mSections.values()) {
            String title = section.title;
            TabLayout.Tab tab = index < mTabs.getTabCount() ? mTabs.getTabAt(index) : null;
            if (tab == null) {
                tab = mTabs.newTab();
                mTabs.addTab(tab, false);
            }
            if (!(tab.getTag() instanceof Integer) || (Integer) tab.getTag() != section.id) {
                tab.setTag(section.id);
            }
            if (!title.contentEquals(tab.getText() != null ? tab.getText() : "")) {
                tab.setText(title);
            }

            if (!mPosts.selected() && section.id == mActiveSectionId && !tab.isSelected()) {
                tab.select();
            }
            index++;
        }
        if (mPosts.available()) {
            TabLayout.Tab tab = mTabs.getTabAt(index);
            if (tab == null) {
                tab = mTabs.newTab();
                mTabs.addTab(tab, false);
            }
            tab.setTag(mPosts).setText(R.string.posts_title);
            if (mPosts.selected() && !tab.isSelected()) tab.select();
            index++;
        }
        while (mTabs.getTabCount() > index) {
            mTabs.removeTabAt(mTabs.getTabCount() - 1);
        }

        // Tab bar only earns its space with 2+ sections; a single section shows as a plain feed.
        mTabs.setVisibility(index > 1 || mPosts.available() ? View.VISIBLE : View.GONE);

        mSuppressTabCallback = false;
    }

    /** Push the active section's videos into the grid. */
    private void showSurface() {
        boolean shorts = !mPosts.selected() && mActiveSectionId == ChannelTabs.SHORTS;
        boolean streams = !mPosts.selected() && mActiveSectionId == ChannelTabs.STREAMS;
        mShorts.show(shorts);
        mStreams.show(streams);
        mSwipe.setVisibility(mPosts.selected() || shorts || streams ? View.GONE : View.VISIBLE);
    }

    private void showActiveSection(boolean scrollToTop) {
        showSurface();
        Section active = mSections.get(mActiveSectionId);
        mLastPaginationTriggerCount = -1;
        syncLoadMoreFooter();
        boolean standard = mActiveSectionId != ChannelTabs.SHORTS && mActiveSectionId != ChannelTabs.STREAMS;
        mAdapter.submitList(standard && active != null ? new ArrayList<>(active.videos) : new ArrayList<>());
        if (scrollToTop) {
            mGrid.scrollToPosition(0);
        }
    }

    // ---------------------------------------------------------------------------------
    // Lifecycle
    // ---------------------------------------------------------------------------------

    @Override
    protected void onResume() {
        super.onResume();
        if (mHeader != null) mHeader.onResume();

        // REORDER_TO_FRONT may reuse an existing channel Activity, bypassing onCreate entirely.
        // Complete a watch-page channel handoff here as well so that path still becomes mini mode.
        if (MiniPlayerBridge.completePendingNavigation()) {
            mAnimateMiniFromPlayer = true;
            overridePendingTransition(0, 0);
        }

        if (mPresenter != null) {
            mPresenter.onViewResumed();
        }
        // Last-resumed host wins: a video opened from this channel minimizes back onto it.
        MiniPlayerBridge.registerMiniHost(this);
        if (mMiniPlayer != null) {
            mMiniPlayer.sync(mAnimateMiniFromPlayer);
            mAnimateMiniFromPlayer = false;
        }
    }

    @Override
    public boolean prepareMiniPlayerForHandoff(Runnable onDrawn) {
        return mMiniPlayer != null && mMiniPlayer.prepareForHandoff(onDrawn);
    }

    @Override
    public Class<?> getMiniHostViewClass() {
        return ChannelView.class;
    }

    @Override
    public int getMiniCardBottomOffsetPx() {
        // Overlay card (mobile_mini_player_overlay.xml) sits flush at the content bottom.
        return 0;
    }

    @Override
    public android.graphics.Rect getMiniCardBoundsOnScreen() {
        return mMiniPlayer != null ? mMiniPlayer.getBoundsOnScreen() : null;
    }

    @Override
    public void detachMiniVideoForPip() {
        if (mMiniPlayer != null) mMiniPlayer.detachVideoForPip();
    }

    @Override
    protected void onPause() {
        if (mHeader != null) mHeader.cancel();
        super.onPause();
        // NEWTUBE(motion): a docked card stays up frozen until the player covers it.
        if (mMiniPlayer != null) {
            mMiniPlayer.onHostPause();
        }
        if (mPresenter != null) {
            mPresenter.onViewPaused();
        }
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (mMiniPlayer != null) {
            mMiniPlayer.onHostStop();
        }
    }

    @Override
    protected void onDestroy() {
        if (mPosts != null) mPosts.dispose();
        if (mShorts != null) mShorts.dispose();
        if (mStreams != null) mStreams.dispose();
        mChannelSearch.destroy();
        if (mHeader != null) mHeader.destroy();
        MiniPlayerBridge.unregisterMiniHost(this);
        mTornDown = true;
        mChannelGeneration++;
        mTabRequests.dispose();

        if (mPresenter != null && mPresenter.getView() == this) {
            mPresenter.onViewDestroyed();
        }

        super.onDestroy();
    }

    private void handleBack() {
        if (mChannelSearch.close()) return;
        if (mHeader != null && mHeader.closeAbout()) return;
        if (mPresenter != null && mPresenter.getView() == this) {
            mPresenter.onFinish();
        }

        finish();
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        mChannelSearch.updateLayout(newConfig);

        if (mLayoutManager != null) {
            mLayoutManager.setSpanCount(
                    com.newtube.mobile.ui.common.MobileGrid.computeSpanCount(newConfig));
            mGrid.invalidateItemDecorations();
        }
    }

    // ---------------------------------------------------------------------------------
    // ChannelView
    // ---------------------------------------------------------------------------------

    @Override
    public void update(VideoGroup group) {
        receive(group, -1, false);
    }

    private void receive(VideoGroup group, int sourceTab, boolean upcoming) {
        if (group == null) {
            return;
        }

        runOnUiThread(() -> {
            if (mTornDown) return;
            int id = group.getId();
            if (mHeader != null) mHeader.bindReference(group.getVideos());
            ChannelTabs.Row row = mRows.get(id);
            boolean isNewSection = row == null;
            List<Video> shown = ShortsFilter.withoutShorts(group.getVideos()); // NEWTUBE(shorts)
            // Linked upcoming and archive pages can both be titled "Live". Preserve the
            // destination on the incoming cards, even if those pages share a row ID.
            if (upcoming && shown != null) {
                for (Video card : shown) {
                    if (card.videoId != null && !card.isLive && !card.isLiveEnd) card.isUpcoming = true;
                }
            }
            boolean content = group.getAction() != VideoGroup.ACTION_REMOVE && group.getAction() != VideoGroup.ACTION_SYNC;
            int shortsDropped = (group.getVideos() != null ? group.getVideos().size() : 0)
                    - (shown != null ? shown.size() : 0);
            mFilteredEmpty |= content && shortsDropped > 0;
            // The dedicated Shorts grid has its own source. Any other
            // section keeps its tab while it has more to load, even if this page was all Shorts
            // (its last Short is the next page's anchor); one with nothing now and nothing more to
            // load, or nothing to continue from, is left out.
            if (isNewSection && content && (shown == null || shown.isEmpty())
                    && (ShortsFilter.isShortsSection(group.getTitle(), getString(R.string.header_shorts), group.getVideos())
                        || group.getNextPageKey() == null || group.isEmpty())) {
                return;
            }

            if (content) {
                maybeNameFromVideos(group.getVideos());
            }

            if (!content && row == null) return;
            if (row == null || group.getAction() == VideoGroup.ACTION_REPLACE) {
                row = new ChannelTabs.Row(group.getTitle(), group.getMediaGroup());
                if (sourceTab == ChannelTabs.STREAMS && group.getType() == MediaGroup.TYPE_CHANNEL_UPLOADS) {
                    row.streams = true;
                }
                mRows.put(id, row);
            }
            switch (group.getAction()) {
                case VideoGroup.ACTION_REMOVE:
                    row.cards.removeAll(group.getVideos());
                    break;
                case VideoGroup.ACTION_SYNC:
                    for (Video item : group.getVideos()) {
                        int index = row.cards.indexOf(item);
                        if (index >= 0) row.cards.set(index, item);
                    }
                    mAdapter.refreshItems(group.getVideos());
                    break;
                case VideoGroup.ACTION_PREPEND:
                    row.cards.addAll(0, shown);
                    break;
                default:
                    // Continuations can contain every prior page as well.
                    java.util.Set<Video> seen = new java.util.HashSet<>(row.cards);
                    for (Video item : shown) {
                        if (seen.add(item)) row.cards.add(item);
                    }
                    break;
            }
            if (content) row.group = group;
            Section paging = mSections.get(mPagingSectionId);
            if (paging != null && paging.group != null && paging.group.getId() == id) mPagingSectionId = -1;
            regroup(content ? group : null, shortsDropped);
            if (sourceTab == -1 && content && ChannelTabShortcuts.isShortcutRow(shown)) {
                loadLinkedTabs(shown);
            }
        });
    }

    // Some channels only expose a link to a tab. Resolve it once, never render the
    // navigation tiles as content and never recurse into links returned by a tab.
    private void loadLinkedTabs(List<Video> links) {
        int generation = mChannelGeneration;
        for (Video link : links) {
            if (link.mediaItem == null) continue;
            int tab = ChannelTabs.claimLinkedTab(link, mPresenter.getOpenedChannelId(), mRequestedDestinations);
            if (tab < 0) continue;
            boolean upcoming = "upcoming".equals(ChannelTabShortcuts.destinationKey(link.title, link.playlistParams));
            if (upcoming && com.liskovsoft.youtubeapi.service.internal.MediaServiceData.instance()
                    .isContentHidden(com.liskovsoft.youtubeapi.service.internal.MediaServiceData.CONTENT_UPCOMING_CHANNEL)) continue;
            mTabRequests.add(YouTubeServiceManager.instance().getContentService()
                    .getChannelObserve(link.mediaItem).subscribe(groups -> runOnUiThread(() -> {
                        if (generation != mChannelGeneration || mTornDown) return;
                        for (MediaGroup media : groups) {
                            if (media != null && media.getMediaItems() != null) receive(VideoGroup.from(media), tab, upcoming);
                        }
                    }), error -> com.liskovsoft.smartyoutubetv2.common.misc.NetPath.log(
                            "channel-tab unavailable tab=" + tab)));
        }
    }

    private void regroup(VideoGroup landed, int dropped) {
        ChannelTabs tabs = new ChannelTabs();
        for (ChannelTabs.Row source : mRows.values()) tabs.add(source);
        Map<Integer, Section> previous = new LinkedHashMap<>(mSections);
        mSections.clear();
        for (Video video : mStreams.source) tabs.items(ChannelTabs.VIDEOS).remove(video.videoId);
        addTab(tabs, previous, ChannelTabs.VIDEOS, R.string.mobile_channel_tab_videos, landed, dropped);
        if (!mShorts.source.isEmpty()) {
            Section shorts = new Section(ChannelTabs.SHORTS, getString(R.string.channel_clips_tab));
            shorts.videos.addAll(mShorts.source);
            mSections.put(shorts.id, shorts);
        }
        for (Video video : mStreams.source) {
            tabs.addStream(video);
        }
        addTab(tabs, previous, ChannelTabs.STREAMS, R.string.mobile_channel_tab_streams, landed, dropped);
        Section streams = mSections.get(ChannelTabs.STREAMS);
        if (streams != null) {
            ChannelTabs.orderStreams(streams.videos);
            mStreams.submit(streams.videos);
        }
        addTab(tabs, previous, ChannelTabs.PLAYLISTS, R.string.mobile_channel_tab_playlists, landed, dropped);

        for (Section tab : mSections.values()) {
            if (tab.title.equals(mRestoreSectionTitle)) {
                mActiveSectionId = tab.id;
                mRestoreSectionTitle = null;
                mPickedTab = true;
            }
        }
        if (!mPickedTab || !mSections.containsKey(mActiveSectionId)) {
            mActiveSectionId = mSections.isEmpty() ? -1 : mSections.keySet().iterator().next();
            if (mActiveSectionId == ChannelTabs.SHORTS && mSections.size() > 1) {
                mActiveSectionId = mSections.containsKey(ChannelTabs.STREAMS)
                        ? ChannelTabs.STREAMS : ChannelTabs.PLAYLISTS;
            }
        }
        if (hasContent()) hideLoadState();
        else mFilteredEmpty = true;
        rebuildTabs();
        showActiveSection(false);
    }

    private void addTab(ChannelTabs tabs, Map<Integer, Section> previous, int id, int label,
                        VideoGroup landed, int dropped) {
        VideoGroup page = tabs.continuation(id);
        if (tabs.items(id).isEmpty() && page == null) return;
        Section tab = previous.get(id);
        if (tab == null) tab = new Section(id, getString(label));
        tab.videos.clear();
        tab.videos.addAll(tabs.items(id).values());
        boolean changedSource = tab.group != page;
        tab.group = page;
        if (page != null && (page == landed || changedSource || tab.videos.isEmpty())) {
            tab.topUp.onPageLanded(tab.videos.isEmpty() ? 1 : dropped);
        }
        mSections.put(id, tab);
    }

    @Override
    public void setPosition(int index) {
        runOnUiThread(() -> {
            if (index >= 0 && index < mTabs.getTabCount()) {
                TabLayout.Tab tab = mTabs.getTabAt(index);
                if (tab != null) {
                    tab.select(); // routes through the listener -> shows that section
                }
            }
        });
    }

    @Override
    public void clear() {
        runOnUiThread(() -> {
            if (!mSwipe.isRefreshing()) mChannelSearch.close();
            mChannelGeneration++;
            mTabRequests.clear();
            mRequestedDestinations.clear();
            mRows.clear();
            mPickedTab = false;
            mSections.clear();
            String id = mPresenter.getOpenedChannelId();
            boolean switched = !java.util.Objects.equals(id, mHeaderChannelId);
            mShorts.reset(id);
            mStreams.reset(id);
            mPosts.reset(id, mPresenter.isPostsSelected());
            mSwipe.setVisibility(mPosts.selected() ? View.GONE : View.VISIBLE);
            mFilteredEmpty = false;
            mActiveSectionId = -1;
            mLastPaginationTriggerCount = -1;
            mLoadMoreFailedSectionId = -1;
            mPagingSectionId = -1;
            if (switched || !mSwipe.isRefreshing()) {
                mRestoreSectionTitle = null; // only a refresh's own clear carries the tab over
                applyChannelTitle();
                if (switched) bindChannelHeader(id);
            }
            mSuppressTabCallback = true;
            mTabs.removeAllTabs();
            mTabs.setVisibility(View.GONE);
            if (mPosts.selected()) rebuildTabs();
            mSuppressTabCallback = false;
            syncLoadMoreFooter();
            mAdapter.submitList(new ArrayList<>());
            hideLoadState();
        });
    }

    @Override
    public void showProgressBar(boolean show) {
        runOnUiThread(() -> {
            if (!show && topUpActiveIfShort()) {
                return; // NEWTUBE(shorts): another page is on its way - still loading
            }
            // Pull-to-refresh draws its own spinner; don't stack the centered one over it.
            mProgressBar.setVisibility(show && !mSwipe.isRefreshing() ? View.VISIBLE : View.GONE);
            if (!show) {
                mSwipe.setRefreshing(false);
                showEmptyIfFiltered();
            }
        });
    }

    /**
     * NEWTUBE(shorts): the page loaded, but the Shorts filter left no card in any tab (a channel of
     * only Shorts, or a Shorts list reached some other way) - the empty state, never a blank page
     * (#63). ShortsFilter drops the tiles that lead to a Shorts list; this is the safety net.
     */
    private void showEmptyIfFiltered() {
        if (mFilteredEmpty && !hasContent() && !mLoadState.isShowing()) {
            mGrid.setVisibility(View.GONE);
            mLoadState.show(LoadFailure.EMPTY);
        }
    }

    /**
     * NEWTUBE(page-load-errors): the first load put nothing on screen. Rows still on screen (a
     * pull-to-refresh that failed) stay - stale rows beat a full-page error, as on Home - with a
     * snackbar saying the refresh failed. Otherwise the grid gives way to the Home-style empty
     * state with Try again.
     */
    @Override
    public void showLoadFailure(int state) {
        runOnUiThread(() -> {
            mSwipe.setRefreshing(false);
            mProgressBar.setVisibility(View.GONE);
            mRestoreSectionTitle = null;

            if (hasContent()) {
                if (state != LoadFailure.EMPTY) {
                    MobileSnackbar.show(this, getString(state == LoadFailure.NO_CONNECTION
                                    ? R.string.mobile_empty_no_connection : R.string.mobile_refresh_error), null, null, 1_500);
                }
                return;
            }

            mGrid.setVisibility(View.GONE);
            mLoadState.show(state);
        });
    }

    /** NEWTUBE(page-load-errors): a next page failed - footer row with Try again, rows stay. */
    @Override
    public void showLoadMoreFailure() {
        runOnUiThread(() -> {
            mLoadMoreFailedSectionId = mPagingSectionId != -1 ? mPagingSectionId : mActiveSectionId;
            if (mLoadMoreFailedSectionId == ChannelTabs.STREAMS) mStreams.retryNative(this::retryLoadMore);
            syncLoadMoreFooter();
        });
    }
}
