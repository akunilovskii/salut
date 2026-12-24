package com.newtube.mobile.ui.playback;

import android.content.res.ColorStateList;
import android.content.res.Resources;
import android.graphics.Color;
import android.icu.text.BreakIterator;
import android.icu.text.CompactDecimalFormat;
import android.text.Layout;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.StaticLayout;
import android.text.TextDirectionHeuristics;
import android.text.TextUtils;
import android.text.method.LinkMovementMethod;
import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.activity.ComponentActivity;
import androidx.activity.OnBackPressedCallback;
import androidx.core.view.ViewCompat;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;
import androidx.core.widget.NestedScrollView;

import com.liskovsoft.mediaserviceinterfaces.data.MediaDescription;
import com.liskovsoft.smartyoutubetv2.tv.R;
import com.newtube.mobile.ui.common.ChannelAvatar;

import java.util.function.BooleanSupplier;
import java.util.regex.Pattern;

final class WatchDetailsPanel {
    private static final Pattern VIEW_COUNT_LABEL = Pattern.compile(
            "(?iu)^(.+?)[\\s\\p{Zs}]+(?:views?|watching(?: now)?|просмотр(?:а|ов)?|смотр(?:ит|ят))$");
    private static final Pattern WHOLE_COUNT = Pattern.compile(
            "[\\p{Nd}]{1,3}(?:[\\p{Zs},.'’٬]\\p{Nd}{3})+|\\p{Nd}+");
    private static final int MIN_PREVIEW_LINES = 5;
    private static final int MAX_PREVIEW_LINES = 7;

    private final View mRoot;
    private final View mPage;
    private final NestedScrollView mScroll;
    private final TextView mTitle;
    private final View mChannel;
    private final TextView mAuthor;
    private final ChannelAvatar mAvatar;
    private final View mStats;
    private final View mLikes;
    private final View mViews;
    private final View mDate;
    private final WatchDescriptionCard mCard;
    private final WatchDescriptionBody mBody;
    private final TextView mToggle;
    private final WatchDescriptionText.Actions mActions;
    private final OnBackPressedCallback mBack = new OnBackPressedCallback(false) {
        @Override public void handleOnBackPressed() {
            if (mTranscriptOpen) backFromTranscript();
            else close();
        }
    };
    private boolean mOpen;
    private final ImageView mClose;
    private final int mDescriptionCloseMargin;
    private WatchTranscriptPanel mTranscript;
    private boolean mTranscriptOpen;
    private boolean mSuspended;
    private boolean mExpanded;
    private int mPageAccessibility;
    private MediaDescription mDescription;
    private String mVideoId;
    private Spanned mBodyText;
    private CharSequence mPreview;
    private int mPreviewWidth;
    private int mPreviewLines;

    WatchDetailsPanel(ComponentActivity activity, View root, View page, View header,
                      BooleanSupplier prepare, Runnable openChannel, WatchDescriptionText.Actions actions) {
        mRoot = root;
        mPage = page;
        mActions = actions;
        mScroll = root.findViewById(R.id.mobile_watch_details_scroll);
        mTitle = root.findViewById(R.id.mobile_watch_details_title);
        mChannel = root.findViewById(R.id.mobile_watch_details_channel);
        mAuthor = root.findViewById(R.id.mobile_watch_details_author);
        mAvatar = new ChannelAvatar((ImageView) root.findViewById(R.id.mobile_watch_details_avatar));
        mStats = root.findViewById(R.id.mobile_watch_details_stats);
        mLikes = root.findViewById(R.id.mobile_watch_details_likes);
        mViews = root.findViewById(R.id.mobile_watch_details_views);
        mDate = root.findViewById(R.id.mobile_watch_details_date);
        mCard = root.findViewById(R.id.mobile_watch_details_card);
        mBody = root.findViewById(R.id.mobile_watch_details_text);
        mToggle = root.findViewById(R.id.mobile_watch_details_toggle);
        mClose = root.findViewById(R.id.mobile_watch_details_close);
        mDescriptionCloseMargin = ((android.widget.FrameLayout.LayoutParams) mClose.getLayoutParams()).getMarginEnd();
        mClose.setOnClickListener(view -> close());
        mTitle.addOnLayoutChangeListener((view, l, t, r, b, oldL, oldT, oldR, oldB) -> alignDescriptionClose());
        activity.getOnBackPressedDispatcher().addCallback(activity, mBack);
        header.setOnClickListener(view -> {
            if (prepare.getAsBoolean()) open();
        });
        ViewCompat.replaceAccessibilityAction(header,
                AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_CLICK,
                root.getResources().getString(R.string.mobile_watch_description), (view, arguments) -> view.performClick());
        mChannel.setOnClickListener(view -> openChannel.run());
        mBody.setMovementMethod(LinkMovementMethod.getInstance());
        mToggle.setOnClickListener(view -> {
            mExpanded = !mExpanded;
            renderBody(mPreviewWidth);
        });
        mCard.setOnMeasureContentWidth(width -> {
            if (width != mPreviewWidth) renderBody(width);
        });
        ViewCompat.setAccessibilityPaneTitle(root, root.getResources().getString(R.string.mobile_watch_description));
    }

    void bind(String videoId, CharSequence title, String author, String channelId, String avatarUrl,
              String likes, String views, String date, MediaDescription description) {
        mTitle.setText(title);
        mAuthor.setText(author);
        mChannel.setVisibility(TextUtils.isEmpty(author) ? View.GONE : View.VISIBLE);
        mAvatar.bind(channelId, avatarUrl);
        mAvatar.loadProfileIfMissing();

        boolean hasLikes = setStat(mLikes, TextUtils.isEmpty(likes) ? null : likes + "\n"
                + mRoot.getResources().getString(R.string.mobile_watch_stat_likes));
        boolean hasViews = setStat(mViews, views);
        boolean hasDate = setStat(mDate, date);
        mStats.setVisibility(hasLikes || hasViews || hasDate ? View.VISIBLE : View.GONE);

        if (description == mDescription && TextUtils.equals(videoId, mVideoId)) return;
        mDescription = description;
        mVideoId = videoId;
        refreshText();
    }

    static String viewsStat(Resources resources, String source, boolean live) {
        if (TextUtils.isEmpty(source)) return null;
        source = source.trim();
        if (source.isEmpty()) return null;
        var label = VIEW_COUNT_LABEL.matcher(source);
        boolean hasLabel = label.matches();
        if (!hasLabel && !Character.isDigit(source.codePointAt(0))) return source;
        String value = hasLabel ? label.group(1) : source;
        if (!hasLabel && value.contains(" ") && !WHOLE_COUNT.matcher(value).matches()) return source;
        if (!live && WHOLE_COUNT.matcher(value).matches()) {
            String digits = value.replaceAll("[^\\p{Nd}]", "");
            if (digits.length() >= 5 && digits.length() <= 18) {
                value = CompactDecimalFormat.getInstance(resources.getConfiguration().getLocales().get(0),
                        CompactDecimalFormat.CompactStyle.SHORT).format(Long.parseLong(digits));
            }
        }
        return value + "\n" + resources.getString(live
                ? R.string.mobile_watch_stat_watching : R.string.mobile_watch_stat_views);
    }

    private static boolean setStat(View view, String text) {
        boolean available = !TextUtils.isEmpty(text);
        view.setVisibility(available ? View.VISIBLE : View.GONE);
        view.setContentDescription(text);
        ViewCompat.setScreenReaderFocusable(view, available);
        TextView value = view.findViewById(R.id.mobile_watch_details_stat_value);
        TextView caption = view.findViewById(R.id.mobile_watch_details_stat_caption);
        int separator = available ? text.indexOf('\n') : -1;
        value.setMaxLines(separator < 0 ? 2 : 1);
        value.setText(separator < 0 ? text : text.substring(0, separator));
        caption.setText(separator < 0 ? null : text.substring(separator + 1));
        caption.setVisibility(separator < 0 ? View.GONE : View.VISIBLE);
        return available;
    }

    void attachTranscript(WatchTranscriptPanel.CueLoader loader, java.util.function.LongConsumer seek,
                          java.util.function.LongSupplier playbackPosition) {
        mTranscript = new WatchTranscriptPanel(mRoot, loader, seek, playbackPosition,
                this::openTranscript, this::backFromTranscript);
    }

    void setTranscriptTracks(java.util.List<com.liskovsoft.mediaserviceinterfaces.data.MediaSubtitle> tracks) {
        if (mTranscript != null) mTranscript.setTracks(tracks);
    }

    void setTranscriptChapters(java.util.List<com.liskovsoft.smartyoutubetv2.common.app.models.data.Video> chapters) {
        if (mTranscript != null) mTranscript.setChapters(chapters);
    }

    void setTranscriptHostActive(boolean active) {
        if (mTranscript != null) mTranscript.setHostActive(active);
    }

    void resetTranscript() {
        if (mTranscript != null) mTranscript.reset();
    }

    private void alignDescriptionClose() {
        var text = mTitle.getLayout();
        if (text == null || mTranscriptOpen) return;
        float center = mTitle.getTop() + mTitle.getTotalPaddingTop()
                + (text.getLineTop(0) + text.getLineBottom(0)) / 2f;
        mClose.setTranslationY(center - mClose.getLayoutParams().height / 2f);
    }

    private void openTranscript() {
        if (!mOpen || mTranscriptOpen || !mTranscript.show()) return;
        mTranscriptOpen = true;
        mClose.setTranslationY(0);
        mClose.setBackgroundResource(R.drawable.bg_watch_details_close);
        mClose.setImageTintList(ColorStateList.valueOf(Color.WHITE));
        mScroll.setVisibility(View.INVISIBLE);
        setCloseMargin(Math.round(2 * mRoot.getResources().getDisplayMetrics().density));
        mClose.setContentDescription(mRoot.getResources().getString(R.string.mobile_watch_transcript_close));
    }

    private void backFromTranscript() {
        if (!mTranscriptOpen) return;
        mTranscriptOpen = false;
        mTranscript.hide();
        mScroll.setVisibility(View.VISIBLE);
        setCloseMargin(mDescriptionCloseMargin);
        mClose.setBackgroundResource(0);
        mClose.setImageTintList(mTitle.getTextColors());
        alignDescriptionClose();
        mClose.setContentDescription(mRoot.getResources().getString(R.string.mobile_watch_collapse_description));
    }

    private void setCloseMargin(int margin) {
        var layout = (android.widget.FrameLayout.LayoutParams) mClose.getLayoutParams();
        layout.setMarginEnd(margin);
        mClose.setLayoutParams(layout);
    }

    private void open() {
        if (mOpen) return;
        mExpanded = false;
        mOpen = true;
        renderBody(mPreviewWidth);
        updateVisibility();
        mScroll.scrollTo(0, 0);
    }

    void close() {
        if (!mOpen) return;
        mOpen = false;
        backFromTranscript();
        updateVisibility();
    }

    boolean isOpen() {
        return mOpen;
    }

    void setSuspended(boolean suspended) {
        mSuspended = suspended;
        updateVisibility();
    }

    private void updateVisibility() {
        boolean visible = mOpen && !mSuspended;
        mBack.setEnabled(visible);
        if (mTranscript != null) mTranscript.setDescriptionVisible(visible);
        // Keep the existing page laid out so closing details leaves its exact scroll position.
        if (visible == (mRoot.getVisibility() == View.VISIBLE)) return;
        if (visible) mPageAccessibility = mPage.getImportantForAccessibility();
        mRoot.setVisibility(visible ? View.VISIBLE : View.GONE);
        mPage.setImportantForAccessibility(visible ? View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                : mPageAccessibility);
    }

    void setMorphAlpha(float alpha) {
        mRoot.setAlpha(alpha);
    }

    void release() {
        mAvatar.cancel();
        resetTranscript();
    }

    void refreshText() {
        mBodyText = mDescription == null ? null :
                WatchDescriptionText.render(mBody.getContext(), mDescription, mVideoId, mActions);
        int width = mPreviewWidth;
        mPreviewWidth = -1;
        renderBody(width);
    }

    private void renderBody(int width) {
        boolean hasText = !TextUtils.isEmpty(mBodyText);
        mCard.setVisibility(hasText ? View.VISIBLE : View.GONE);
        if (width != mPreviewWidth) {
            mPreviewWidth = width;
            mPreview = mBodyText;
            if (hasText && width > 0) {
                Layout full = descriptionLayout(mBodyText, mBody, width).build();
                mPreviewLines = previewLineLimit(full);
                if (full.getLineCount() > mPreviewLines) {
                    mPreview = preview(mBodyText, full, mPreviewLines);
                }
            }
        }
        boolean longText = hasText && mPreview != mBodyText;
        mBody.setMaxLines(longText && !mExpanded ? mPreviewLines : Integer.MAX_VALUE);
        mBody.setText(!longText || mExpanded ? mBodyText : mPreview);
        mBody.setFadePreview(longText && !mExpanded);
        mToggle.setVisibility(longText && !mExpanded ? View.VISIBLE : View.GONE);
        mToggle.setText(R.string.mobile_watch_description_more);
    }

    private static int previewLineLimit(Layout layout) {
        // Leave room for a paragraph break and the first line of the next paragraph to fade.
        for (int line = 1; line < Math.min(MAX_PREVIEW_LINES - 1, layout.getLineCount()); line++) {
            int start = layout.getLineStart(line);
            int end = layout.getLineEnd(line);
            if (start < end && TextUtils.getTrimmedLength(layout.getText().subSequence(start, end)) == 0) {
                return Math.max(MIN_PREVIEW_LINES, line + 2);
            }
        }
        return MAX_PREVIEW_LINES;
    }

    private static CharSequence preview(Spanned text, Layout full, int lines) {
        int offset = full.getLineVisibleEnd(lines - 1);
        BreakIterator characters = BreakIterator.getCharacterInstance();
        characters.setText(text.toString());
        if (!characters.isBoundary(offset)) offset = characters.preceding(offset);
        if (offset > full.getLineStart(lines - 1) && text.charAt(offset - 1) == '\uFFFC') offset--;
        return new SpannableStringBuilder(text, 0, offset);
    }

    private static StaticLayout.Builder descriptionLayout(Spanned text, TextView view, int width) {
        return StaticLayout.Builder.obtain(text, 0, text.length(), view.getPaint(), width)
                .setIncludePad(view.getIncludeFontPadding())
                .setLineSpacing(view.getLineSpacingExtra(), view.getLineSpacingMultiplier())
                .setBreakStrategy(view.getBreakStrategy())
                .setHyphenationFrequency(view.getHyphenationFrequency())
                .setTextDirection(view.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL
                        ? TextDirectionHeuristics.FIRSTSTRONG_RTL : TextDirectionHeuristics.FIRSTSTRONG_LTR);
    }
}
