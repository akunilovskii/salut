package com.newtube.mobile.ui.playback;

import android.content.Context;
import android.text.Editable;
import android.text.TextWatcher;
import android.text.format.DateUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.PopupWindow;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.widget.ListPopupWindow;
import androidx.core.view.ViewCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.liskovsoft.mediaserviceinterfaces.data.MediaSubtitle;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.tv.R;
import com.newtube.mobile.player.Media3SourceFactory;
import com.newtube.mobile.player.Media3SourceFactory.TranscriptCue;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.function.LongConsumer;
import java.util.function.LongSupplier;

import io.reactivex.rxjava3.android.schedulers.AndroidSchedulers;
import io.reactivex.rxjava3.core.Single;
import io.reactivex.rxjava3.disposables.Disposable;
import io.reactivex.rxjava3.schedulers.Schedulers;

final class WatchTranscriptPanel {
    private static final long HIGHLIGHT_LEAD_MS = 150;
    private static final long FOLLOW_SAMPLE_MS = 25;
    interface CueLoader {
        List<TranscriptCue> load(MediaSubtitle track) throws IOException;
    }

    private record TrackResult(MediaSubtitle track, List<TranscriptCue> cues) {}
    private record Row(TranscriptCue cue, String heading, int cueIndex) {}

    private final View mRoot;
    private final View mEntry;
    private final EditText mSearch;
    private final View mClearSearch;
    private final TextView mStatus;
    private final TextView mLanguage;
    private final RecyclerView mList;
    private final LinearLayoutManager mLayout;
    private final CueAdapter mAdapter;
    private final CueLoader mLoader;
    private final LongConsumer mSeek;
    private final LongSupplier mPlaybackPosition;
    private final Runnable mFollowTick = () -> refreshFollow(false);
    private List<MediaSubtitle> mTracks = List.of();
    private List<TranscriptCue> mCues = List.of();
    private List<Video> mChapters = List.of();
    private MediaSubtitle mSelected;
    private Disposable mRequest;
    private AlertDialog mLanguageDialog;
    private ListPopupWindow mMenu;
    private boolean mHostActive = true;
    private boolean mDescriptionVisible;
    private boolean mOpen;
    private boolean mProbed;
    private boolean mFollow = true;
    private int mRequestVersion;
    private int mActiveCue = -1;
    private int[] mCueRows = new int[0];

    WatchTranscriptPanel(View details, CueLoader loader, LongConsumer seek, LongSupplier playbackPosition,
                         Runnable open, Runnable back) {
        mRoot = details.findViewById(R.id.mobile_watch_transcript_panel);
        mEntry = details.findViewById(R.id.mobile_watch_transcript_entry);
        mLoader = loader;
        mSeek = seek;
        mPlaybackPosition = playbackPosition;
        mEntry.findViewById(R.id.mobile_watch_transcript_show).setOnClickListener(view -> open.run());
        mRoot.findViewById(R.id.mobile_watch_transcript_back).setOnClickListener(view -> back.run());
        mSearch = mRoot.findViewById(R.id.mobile_watch_transcript_query);
        mClearSearch = mRoot.findViewById(R.id.mobile_watch_transcript_clear);
        mStatus = mRoot.findViewById(R.id.mobile_watch_transcript_status);
        mLanguage = mRoot.findViewById(R.id.mobile_watch_transcript_language);
        mList = mRoot.findViewById(R.id.mobile_watch_transcript_cues);
        mLayout = new LinearLayoutManager(mRoot.getContext());
        mList.setLayoutManager(mLayout);
        mAdapter = new CueAdapter();
        mList.setAdapter(mAdapter);
        mClearSearch.setOnClickListener(view -> mSearch.setText(""));
        mRoot.findViewById(R.id.mobile_watch_transcript_menu).setOnClickListener(this::showMenu);
        mSearch.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                mClearSearch.setVisibility(s.length() == 0 ? View.GONE : View.VISIBLE);
                rebuildRows();
            }
            @Override public void afterTextChanged(Editable s) {}
        });
        mList.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override public void onScrollStateChanged(RecyclerView list, int state) {
                if (state == RecyclerView.SCROLL_STATE_DRAGGING) setFollow(false);
            }
        });
        ViewCompat.setAccessibilityPaneTitle(mRoot, text(R.string.mobile_watch_transcript));
        ViewCompat.setAccessibilityLiveRegion(mStatus, ViewCompat.ACCESSIBILITY_LIVE_REGION_POLITE);
    }

    void setTracks(List<MediaSubtitle> tracks) {
        List<MediaSubtitle> usable = orderedTracks(tracks, locale());
        if (sameTracks(mTracks, usable)) return;
        mTracks = usable;
        if (mSelected == null) {
            cancelRequest();
            mProbed = false;
            probe();
        }
    }

    void setChapters(List<Video> chapters) {
        mChapters = List.copyOf(chapters);
        if (mOpen) rebuildRows();
    }

    void setDescriptionVisible(boolean visible) {
        if (visible && !mDescriptionVisible && (mRequest == null || mRequest.isDisposed())) mProbed = false;
        mDescriptionVisible = visible;
        probe();
        refreshFollow(false);
    }

    boolean show() {
        if (mCues.isEmpty()) return false;
        mOpen = true;
        mFollow = true;
        mRoot.setVisibility(View.VISIBLE);
        mRoot.requestFocus();
        rebuildRows();
        refreshFollow(true);
        return true;
    }

    void hide() {
        mOpen = false;
        refreshFollow(false);
        if (mMenu != null) mMenu.dismiss();
        if (mLanguageDialog != null) mLanguageDialog.dismiss();
        hideSearch();
        mRoot.setVisibility(View.GONE);
    }

    void reset() {
        hide();
        cancelRequest();
        mTracks = List.of();
        mChapters = List.of();
        mCues = List.of();
        mSelected = null;
        mProbed = false;
        mActiveCue = -1;
        mEntry.setVisibility(View.GONE);
        mLanguage.setText(null);
        mStatus.setVisibility(View.GONE);
        rebuildRows();
    }

    void setHostActive(boolean active) {
        mHostActive = active;
        refreshFollow(false);
    }

    private void setFollow(boolean follow) {
        mFollow = follow;
        if (mMenu != null && mMenu.isShowing()) {
            mMenu.getListView().setItemChecked(1, follow);
        }
        refreshFollow(follow);
    }

    private void refreshFollow(boolean forceScroll) {
        mRoot.removeCallbacks(mFollowTick);
        if (!mOpen || !mFollow || !mDescriptionVisible || !mHostActive) return;
        setActiveCue(activeCue(mCues, mPlaybackPosition.getAsLong(), HIGHLIGHT_LEAD_MS), forceScroll);
        mRoot.postDelayed(mFollowTick, FOLLOW_SAMPLE_MS);
    }

    private void probe() {
        if (!mDescriptionVisible || mProbed || mTracks.isEmpty() || mSelected != null) return;
        mProbed = true;
        // Prefer the app locale and then original captions. Avoid fetching every translated track.
        List<MediaSubtitle> candidates = mTracks.subList(0, Math.min(4, mTracks.size()));
        request(candidates, false);
    }

    private void request(List<MediaSubtitle> candidates, boolean switching) {
        cancelRequest();
        int version = mRequestVersion;
        if (switching) {
            mStatus.setText(R.string.mobile_watch_transcript_loading);
            mStatus.setVisibility(View.VISIBLE);
        }
        mRequest = Single.fromCallable(() -> {
            for (MediaSubtitle track : candidates) {
                if (Thread.currentThread().isInterrupted()) break;
                try {
                    List<TranscriptCue> cues = mLoader.load(track);
                    if (!cues.isEmpty()) return new TrackResult(track, cues);
                } catch (IOException | RuntimeException ignored) {
                    // Unavailable tracks can be skipped. Signed URLs never go into UI or logs.
                }
            }
            return new TrackResult(null, List.of());
        }).subscribeOn(Schedulers.io()).observeOn(AndroidSchedulers.mainThread()).subscribe(
                result -> {
                    if (version != mRequestVersion) return;
                    if (result.cues().isEmpty()) {
                        if (switching) {
                            mStatus.setText(R.string.mobile_watch_transcript_unavailable);
                            mStatus.setVisibility(View.VISIBLE);
                        }
                        return;
                    }
                    mSelected = result.track();
                    mCues = result.cues();
                    mLanguage.setText(trackName(mSelected));
                    mEntry.setVisibility(View.VISIBLE);
                    rebuildRows();
                    refreshFollow(true);
                }, failure -> {
                    if (version == mRequestVersion && switching) {
                        mStatus.setText(R.string.mobile_watch_transcript_unavailable);
                        mStatus.setVisibility(View.VISIBLE);
                    }
                });
    }

    private void cancelRequest() {
        mRequestVersion++;
        if (mRequest != null) mRequest.dispose();
        mRequest = null;
    }

    static List<MediaSubtitle> orderedTracks(List<MediaSubtitle> tracks, Locale locale) {
        if (tracks == null) return List.of();
        var distinct = new LinkedHashMap<String, MediaSubtitle>();
        for (MediaSubtitle track : tracks) {
            if (!Media3SourceFactory.supportsTranscript(track)) continue;
            String code = track.getLanguageCode();
            String key = code == null || code.isEmpty() ? track.getBaseUrl() : code.toLowerCase(Locale.ROOT);
            MediaSubtitle existing = distinct.get(key);
            if (existing == null || trackPriority(track, locale) < trackPriority(existing, locale)) {
                distinct.put(key, track);
            }
        }
        ArrayList<MediaSubtitle> result = new ArrayList<>(distinct.values());
        result.sort(java.util.Comparator.comparingInt(track -> trackPriority(track, locale)));
        return List.copyOf(result);
    }

    private static int trackPriority(MediaSubtitle track, Locale locale) {
        String code = track.getLanguageCode();
        Locale language = code == null ? Locale.ROOT : Locale.forLanguageTag(code);
        boolean translated = android.net.Uri.parse(track.getBaseUrl()).getQueryParameter("tlang") != null;
        int source = translated ? 2 : "asr".equals(track.getType()) ? 1 : 0;
        if (locale.toLanguageTag().equalsIgnoreCase(code)) return source;
        if (!locale.getLanguage().isEmpty() && locale.getLanguage().equals(language.getLanguage())) return 3 + source;
        return 6 + source * 2 + ("en".equals(language.getLanguage()) ? 0 : 1);
    }

    private static boolean sameTracks(List<MediaSubtitle> first, List<MediaSubtitle> second) {
        if (first.size() != second.size()) return false;
        for (int i = 0; i < first.size(); i++) {
            if (!first.get(i).getBaseUrl().equals(second.get(i).getBaseUrl())) return false;
        }
        return true;
    }

    private void showMenu(View anchor) {
        var menu = new ListPopupWindow(anchor.getContext());
        var adapter = new ArrayAdapter<String>(anchor.getContext(), android.R.layout.simple_list_item_1,
                new String[] {text(R.string.mobile_watch_transcript_language), text(R.string.mobile_watch_transcript_follow)}) {
            @Override public int getViewTypeCount() { return 2; }
            @Override public int getItemViewType(int position) { return position; }

            @Override public View getView(int position, View recycled, ViewGroup parent) {
                if (position == 0) return super.getView(position, recycled, parent);
                var view = (android.widget.CheckedTextView) (recycled == null
                        ? android.view.LayoutInflater.from(getContext()).inflate(android.R.layout.simple_list_item_multiple_choice, parent, false)
                        : recycled);
                view.setText(getItem(position));
                view.setChecked(mFollow);
                return view;
            }
        };
        menu.setAdapter(adapter);
        menu.setAnchorView(anchor);
        menu.setDropDownGravity(Gravity.END);
        menu.setContentWidth(dp(220));
        menu.setModal(true);
        menu.setInputMethodMode(PopupWindow.INPUT_METHOD_NOT_NEEDED);
        menu.setOnDismissListener(() -> mMenu = null);
        menu.setOnItemClickListener((parent, view, position, id) -> {
            if (position == 0) {
                menu.dismiss();
                showLanguages();
            } else {
                setFollow(!mFollow);
            }
        });
        mMenu = menu;
        menu.show();
        ListView list = menu.getListView();
        list.setChoiceMode(ListView.CHOICE_MODE_MULTIPLE);
        list.setItemChecked(1, mFollow);
    }

    private void showLanguages() {
        if (mTracks.isEmpty()) return;
        List<MediaSubtitle> tracks = mTracks;
        String[] names = tracks.stream().map(this::trackName).toArray(String[]::new);
        int current = -1;
        for (int i = 0; i < tracks.size(); i++) {
            if (java.util.Objects.equals(tracks.get(i).getLanguageCode(), mSelected.getLanguageCode())) current = i;
        }
        mLanguageDialog = new AlertDialog.Builder(mRoot.getContext())
                .setTitle(R.string.mobile_watch_transcript_language)
                .setSingleChoiceItems(names, current, (dialog, index) -> {
                    dialog.dismiss();
                    MediaSubtitle track = tracks.get(index);
                    if (track == mSelected || (track.getLanguageCode() != null
                            && track.getLanguageCode().equals(mSelected.getLanguageCode()))) {
                        cancelRequest();
                        rebuildRows();
                    } else {
                        request(List.of(track), true);
                    }
                }).create();
        mLanguageDialog.setOnDismissListener(dialog -> mLanguageDialog = null);
        mLanguageDialog.show();
    }

    private String trackName(MediaSubtitle track) {
        String name = track.getName();
        if (name != null && !name.isBlank()) return name;
        String code = track.getLanguageCode();
        return code == null || code.isBlank() ? text(R.string.mobile_watch_transcript_language)
                : Locale.forLanguageTag(code).getDisplayName(locale());
    }

    private void hideSearch() {
        keyboard().hideSoftInputFromWindow(mSearch.getWindowToken(), 0);
        mSearch.clearFocus();
        mSearch.setText("");
    }

    private InputMethodManager keyboard() {
        return mRoot.getContext().getSystemService(InputMethodManager.class);
    }

    private void rebuildRows() {
        String query = searchQuery();
        boolean searching = !query.isEmpty();
        var rows = new ArrayList<Row>();
        mCueRows = new int[mCues.size()];
        java.util.Arrays.fill(mCueRows, -1);
        int chapter = 0;
        for (int i = 0; i < mCues.size(); i++) {
            TranscriptCue cue = mCues.get(i);
            if (searching && !cue.text().toLowerCase(Locale.ROOT).contains(query)) continue;
            Video heading = null;
            while (!searching && chapter < mChapters.size()
                    && mChapters.get(chapter).startTimeMs <= cue.startMs()) {
                heading = mChapters.get(chapter++);
            }
            if (heading != null && heading.title != null && !heading.title.isBlank()) {
                rows.add(new Row(null, heading.title, -1));
            }
            mCueRows[i] = rows.size();
            rows.add(new Row(cue, null, i));
        }
        mAdapter.rows = rows;
        mAdapter.notifyDataSetChanged();
        mStatus.setText(R.string.mobile_watch_transcript_no_matches);
        mStatus.setVisibility(rows.isEmpty() && !query.isEmpty() ? View.VISIBLE : View.GONE);
    }

    static int activeCue(List<TranscriptCue> cues, long positionMs, long leadMs) {
        int left = 0;
        int right = cues.size();
        while (left < right) {
            int mid = (left + right) >>> 1;
            if (cues.get(mid).startMs() <= positionMs + leadMs) left = mid + 1;
            else right = mid;
        }
        if (left == 0) return -1;
        TranscriptCue cue = cues.get(left - 1);
        return cue.endMs() <= cue.startMs() || positionMs < cue.endMs() ? left - 1 : -1;
    }

    private void setActiveCue(int next, boolean forceScroll) {
        int previous = mActiveCue;
        mActiveCue = next;
        if (next != previous) {
            notifyCue(previous);
            notifyCue(next);
        }
        if ((next != previous || forceScroll) && next >= 0 && mFollow && mOpen
                && searchQuery().isEmpty() && mCueRows[next] >= 0) {
            int row = mCueRows[next];
            if (forceScroll || row < mLayout.findFirstCompletelyVisibleItemPosition()
                    || row > mLayout.findLastCompletelyVisibleItemPosition()) {
                mLayout.scrollToPositionWithOffset(row, dp(12));
            }
        }
    }

    private void notifyCue(int cue) {
        if (cue >= 0 && cue < mCueRows.length && mCueRows[cue] >= 0) mAdapter.notifyItemChanged(mCueRows[cue]);
    }

    private String searchQuery() { return mSearch.getText().toString().trim().toLowerCase(Locale.ROOT); }

    private String text(int id) { return mRoot.getResources().getString(id); }
    private Locale locale() { return mRoot.getResources().getConfiguration().getLocales().get(0); }
    private int dp(int value) { return Math.round(value * mRoot.getResources().getDisplayMetrics().density); }

    private static final class CueHolder extends RecyclerView.ViewHolder {
        final TextView timestamp;
        final TextView text;

        CueHolder(LinearLayout row, TextView timestamp, TextView text) {
            super(row);
            this.timestamp = timestamp;
            this.text = text;
        }
    }

    private final class CueAdapter extends RecyclerView.Adapter<CueHolder> {
        private List<Row> rows = List.of();

        @Override public CueHolder onCreateViewHolder(ViewGroup parent, int type) {
            Context context = parent.getContext();
            LinearLayout item = new LinearLayout(context);
            item.setGravity(Gravity.TOP);
            item.setPadding(dp(16), dp(12), dp(16), dp(12));
            item.setMinimumHeight(dp(48));
            item.setLayoutParams(new RecyclerView.LayoutParams(-1, -2));
            android.util.TypedValue selectable = new android.util.TypedValue();
            context.getTheme().resolveAttribute(android.R.attr.selectableItemBackground, selectable, true);
            item.setForeground(context.getDrawable(selectable.resourceId));
            TextView timestamp = new TextView(context);
            timestamp.setTextSize(12);
            timestamp.setTextColor(context.getColor(R.color.mobile_color_on_surface_secondary));
            timestamp.setBackgroundResource(R.drawable.bg_watch_transcript_pill);
            timestamp.setGravity(Gravity.CENTER);
            timestamp.setPadding(dp(4), dp(2), dp(4), dp(2));
            item.addView(timestamp, new LinearLayout.LayoutParams(-2, -2));
            timestamp.setMinWidth(dp(38));
            TextView text = new TextView(context);
            text.setTextSize(16);
            item.addView(text, new LinearLayout.LayoutParams(0, -2, 1));
            return new CueHolder(item, timestamp, text);
        }

        @Override public void onBindViewHolder(CueHolder holder, int position) {
            Row row = rows.get(position);
            boolean heading = row.cue() == null;
            boolean active = !heading && mActiveCue == row.cueIndex();
            View item = holder.itemView;
            item.setSelected(active);
            item.setBackgroundResource(active ? R.drawable.bg_watch_transcript_active : android.R.color.transparent);
            holder.timestamp.setVisibility(heading ? View.GONE : View.VISIBLE);
            holder.text.setPaddingRelative(heading ? 0 : dp(8), 0, 0, 0);
            holder.text.setTextColor(item.getContext().getColor(R.color.mobile_color_on_surface));
            holder.text.setTypeface(heading ? android.graphics.Typeface.DEFAULT_BOLD
                    : android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL));
            ViewCompat.setAccessibilityHeading(holder.text, heading);
            ViewCompat.setScreenReaderFocusable(item, !heading);
            if (heading) {
                holder.text.setText(row.heading());
                item.setOnClickListener(null);
                item.setClickable(false);
            } else {
                holder.timestamp.setText(DateUtils.formatElapsedTime(row.cue().startMs() / 1000));
                holder.text.setText(row.cue().text());
                item.setOnClickListener(view -> {
                    mSeek.accept(row.cue().startMs());
                    if (mFollow) refreshFollow(false);
                    else setActiveCue(row.cueIndex(), false);
                });
            }
        }

        @Override public int getItemCount() { return rows.size(); }
    }
}
