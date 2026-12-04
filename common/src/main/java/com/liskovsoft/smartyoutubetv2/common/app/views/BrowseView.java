package com.liskovsoft.smartyoutubetv2.common.app.views;

import com.liskovsoft.smartyoutubetv2.common.app.models.data.SettingsGroup;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.errors.ErrorFragmentData;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.BrowseSection;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.VideoGroup;

public interface BrowseView {
    void addSection(int index, BrowseSection section);
    void removeSection(BrowseSection category);
    void removeAllSections();
    void selectSection(int index, boolean focusOnContent);
    void updateSection(VideoGroup group);
    void updateSection(SettingsGroup group);
    void clearSection(BrowseSection section);
    void selectSectionItem(int index);
    void selectSectionItem(Video item);
    void showError(ErrorFragmentData data);
    void showProgressBar(boolean show);
    boolean isProgressBarShowing();
    void focusOnContent();
    boolean isEmpty();

    /** Whether an explicit grid reload still needs its first displayable replacement. */
    default boolean isAwaitingRefreshReplacement() {
        return false;
    }
    void updateBadge();

    /**
     * The presenter decided the section's content is fresh enough (within its TTL) and skipped
     * the network refetch — whatever the view is painting for this section IS current. Views
     * with stale-while-revalidate machinery should stand down (no fresh REPLACE is coming).
     */
    default void onSectionContentCurrent(int sectionId) {
    }

    /** A first-page network response, excluding cached repaints and continuation pages. */
    default void onSectionRefreshed(int sectionId, java.util.List<Video> videos) {
    }
}
