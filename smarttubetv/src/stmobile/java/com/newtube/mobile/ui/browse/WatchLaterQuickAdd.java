package com.newtube.mobile.ui.browse;

import com.liskovsoft.smartyoutubetv2.common.misc.AppAction;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.lifecycle.DefaultLifecycleObserver;
import androidx.lifecycle.LifecycleOwner;

import com.liskovsoft.mediaserviceinterfaces.MediaItemService;
import com.liskovsoft.mediaserviceinterfaces.data.PlaylistInfo;
import com.liskovsoft.mediaserviceinterfaces.oauth.Account;
import com.liskovsoft.sharedutils.rx.RxHelper;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.BrowsePresenter;
import com.liskovsoft.smartyoutubetv2.common.misc.MediaServiceManager;
import com.liskovsoft.smartyoutubetv2.tv.R;
import com.liskovsoft.youtubeapi.service.YouTubeServiceManager;
import com.newtube.mobile.ui.common.MobileActivity;
import com.newtube.mobile.ui.common.MobileSnackbar;
import com.newtube.mobile.watchlater.WatchLaterAddition;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import io.reactivex.rxjava3.android.schedulers.AndroidSchedulers;
import io.reactivex.rxjava3.core.Observable;
import io.reactivex.rxjava3.disposables.CompositeDisposable;

/** Owns feed actions until their host closes or the selected account changes. */
public final class WatchLaterQuickAdd implements DefaultLifecycleObserver, MediaServiceManager.AccountChangeListener {
    private final MobileActivity mActivity;
    private final CompositeDisposable mActions = new CompositeDisposable();
    private final Set<String> mPending = new HashSet<>();
    private final Map<String, MobileSnackbar.Operation> mPendingNotices = new LinkedHashMap<>();
    private MobileSnackbar.Operation mNotice;

    public WatchLaterQuickAdd(MobileActivity activity) {
        mActivity = activity;
        activity.getLifecycle().addObserver(this);
        MediaServiceManager.instance().addAccountListener(this);
    }

    public void add(Video video, View button) {
        AppAction.WL_ADD.record();
        if (video == null || !video.hasVideo() || video.isPlaylistAsChannel()) {
            return;
        }
        Account account = MediaServiceManager.instance().getSelectedAccount();
        if (account == null || account.isEmpty()) {
            AccountsSheet.show(mActivity, () -> { });
            return;
        }
        String videoId = video.videoId;
        if (!mPending.add(videoId)) {
            return;
        }
        WatchLaterAddition addition = new WatchLaterAddition(storeFor(account));
        MobileSnackbar.Anchor anchor = MobileSnackbar.anchor(button);
        MobileSnackbar.Operation notice = MobileSnackbar.startOperation(mActivity,
                mActivity.getString(R.string.mobile_watch_later_adding), anchor);
        mPendingNotices.put(videoId, notice);
        mActions.add(RxHelper.execute(addition.add(videoId).observeOn(AndroidSchedulers.mainThread()),
                result -> {
                    mPending.remove(videoId);
                    mPendingNotices.remove(videoId);
                    if (result.added) playlistEdited();
                    finishNotice(notice, result.added
                                    ? R.string.mobile_watch_later_added : R.string.mobile_watch_later_already_saved,
                            result.added ? () -> undo(addition, result, anchor) : null);
                }, error -> {
                    mPending.remove(videoId);
                    mPendingNotices.remove(videoId);
                    finishNotice(notice, R.string.mobile_watch_later_add_failed, null);
                }));
    }

    private void finishNotice(MobileSnackbar.Operation notice, int message, Runnable undo) {
        String action = undo == null ? null : mActivity.getString(R.string.mobile_undo);
        notice.complete(mActivity.getString(message), action, undo);
        mNotice = notice;
    }

    private void undo(WatchLaterAddition addition, WatchLaterAddition.Result result, MobileSnackbar.Anchor anchor) {
        AppAction.WL_UNDO.record();
        if (!mPending.add(result.videoId)) {
            return;
        }
        MobileSnackbar.Operation notice = MobileSnackbar.startOperation(mActivity,
                mActivity.getString(R.string.wait_data_loading), anchor);
        mPendingNotices.put(result.videoId, notice);
        mActions.add(RxHelper.execute(addition.undo(result).observeOn(AndroidSchedulers.mainThread()),
                error -> {
                    mPending.remove(result.videoId);
                    mPendingNotices.remove(result.videoId);
                    finishNotice(notice, R.string.mobile_watch_later_undo_failed, null);
                }, () -> {
                    mPending.remove(result.videoId);
                    mPendingNotices.remove(result.videoId);
                    notice.dismiss();
                    playlistEdited();
                }));
    }

    private WatchLaterAddition.Store storeFor(Account account) {
        MediaItemService service = YouTubeServiceManager.instance().getMediaItemService();
        return new WatchLaterAddition.Store() {
            private void requireCurrentAccount() {
                Account current = MediaServiceManager.instance().getSelectedAccount();
                if (mActivity.isDestroyed() || current == null || current.getId() != account.getId()) {
                    throw new IllegalStateException("The selected account changed");
                }
            }

            @Override
            public Observable<List<PlaylistInfo>> playlists(String videoId) {
                requireCurrentAccount();
                return service.getPlaylistsInfoObserve(videoId);
            }

            @Override
            public Observable<Void> add(String playlistId, String videoId) {
                requireCurrentAccount();
                return service.addToPlaylistObserve(playlistId, videoId);
            }

            @Override
            public Observable<Void> remove(String playlistId, String videoId) {
                requireCurrentAccount();
                return service.removeFromPlaylistObserve(playlistId, videoId);
            }
        };
    }

    private void playlistEdited() {
        BrowsePresenter.instance(mActivity).onPlaylistEdited();
    }

    @Override
    public void onAccountChanged(Account account) {
        mActions.clear();
        mPending.clear();
        for (MobileSnackbar.Operation notice : mPendingNotices.values()) {
            notice.dismiss();
        }
        mPendingNotices.clear();
        if (mNotice != null) {
            mNotice.dismiss();
        }
    }

    @Override
    public void onDestroy(@NonNull LifecycleOwner owner) {
        onAccountChanged(null);
        mActions.dispose();
        MediaServiceManager.instance().removeAccountListener(this);
    }
}
