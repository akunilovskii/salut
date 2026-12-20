package com.newtube.mobile.ui.common;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.app.Application;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.TextView;

import com.liskovsoft.smartyoutubetv2.tv.R;
import com.google.android.material.snackbar.Snackbar;
import com.newtube.mobile.ui.dialog.MobileAppDialogActivity;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;
import org.robolectric.annotation.LooperMode;
import org.robolectric.shadows.ShadowSystemClock;
import org.robolectric.shadows.ShadowToast;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * NEWTUBE(snackbar): a message sent while a menu sheet is in front ("Download started" from the
 * download picker) must reach the screen under the sheet whether or not that screen was paused
 * behind the translucent sheet. The Pixel (Android 17) showed neither a Snackbar nor its View
 * action for the watch page's download, while the API-36 emulator, which pauses the screen and
 * resumes it, did. The lifecycle is driven by hand so both orders can be replayed exactly.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, manifest = Config.NONE, application = Application.class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@LooperMode(LooperMode.Mode.PAUSED)
public class MobileSnackbarTest {
    private static final String TEXT = "Download started • 44.7 MB";
    private static final String DONE = "Downloaded • 44.7 MB";

    /** MobileSnackbar installs once per process; keep the callbacks it registered. */
    private static Application.ActivityLifecycleCallbacks sCallbacks;

    private Activity host;
    private MobileAppDialogActivity sheet;

    @Before
    public void setUp() {
        if (sCallbacks == null) {
            MobileSnackbar.install(new Application() {
                @Override
                public void registerActivityLifecycleCallbacks(ActivityLifecycleCallbacks callback) {
                    sCallbacks = callback;
                }
            });
        }
        host = Robolectric.buildActivity(Activity.class).setup().get();
        host.setTheme(R.style.Theme_NewTube);
        sheet = Robolectric.buildActivity(MobileAppDialogActivity.class).get();
        ShadowToast.reset();
    }

    @After
    public void tearDown() {
        sCallbacks.onActivityPaused(host);
        sCallbacks.onActivityStopped(host);
        idle(5_000); // lets any message still waiting end, so the next test starts clean
        host.finish();
    }

    @Test
    public void screenLeftResumedBehindTheSheetStillGetsTheSnackbar() {
        ViewGroup content = host.findViewById(android.R.id.content);
        View opener = new View(host);
        content.addView(opener, new android.widget.FrameLayout.LayoutParams(48, 48));
        sCallbacks.onActivityResumed(host);
        // Android 17: the host can stay resumed under the translucent sheet.
        MobileSnackbar.openMenu(opener, () -> { });
        sCallbacks.onActivityResumed(sheet);

        MobileSnackbar.show(host, TEXT, "View", () -> { });
        sCallbacks.onActivityPaused(sheet); // the sheet closes; the host gets no resume
        idle(400);

        assertEquals(1, countShown(TEXT));
        View bar = content.findViewById(com.google.android.material.R.id.snackbar_text);
        while (bar.getParent() != content) bar = (View) bar.getParent();
        assertEquals(Math.round(4 * host.getResources().getDisplayMetrics().density),
                bar.getTop() - opener.getBottom());
        idle(2_000);
        assertNull("no fallback Toast on top of the Snackbar", ShadowToast.getLatestToast());
    }

    @Test
    public void screenPausedBehindTheSheetGetsItOnResumeOnlyOnce() {
        sCallbacks.onActivityResumed(host);
        sCallbacks.onActivityPaused(host); // API 36: paused under the translucent sheet
        sCallbacks.onActivityResumed(sheet);

        MobileSnackbar.show(host, TEXT, "View", () -> { });
        sCallbacks.onActivityPaused(sheet);
        idle(400);
        assertEquals("waits for the host to resume", 0, countShown(TEXT));

        sCallbacks.onActivityResumed(host);
        idle(400);
        assertEquals(1, countShown(TEXT));
        idle(2_000);
        assertEquals(1, countShown(TEXT));
        assertNull(ShadowToast.getLatestToast());
    }

    @Test
    public void sheetStillOpenKeepsTheMessageForLater() {
        sCallbacks.onActivityResumed(host);
        sCallbacks.onActivityResumed(sheet);

        MobileSnackbar.show(host, TEXT, "View", () -> { });
        idle(400);
        assertEquals("not under an open sheet", 0, countShown(TEXT));
        sCallbacks.onActivityPaused(sheet);
        idle(400);
        assertEquals(1, countShown(TEXT));
    }

    @Test
    public void nothingOnScreenFallsBackToTheToast() {
        sCallbacks.onActivityResumed(host);
        sCallbacks.onActivityResumed(sheet);
        MobileSnackbar.show(host, TEXT, "View", () -> { });
        sCallbacks.onActivityPaused(sheet);
        sCallbacks.onActivityPaused(host);
        sCallbacks.onActivityStopped(host); // the app went to the background
        idle(2_000);

        assertEquals(0, countShown(TEXT));
        assertEquals(TEXT, ShadowToast.getTextOfLatestToast());
    }

    @Test
    public void resumeRunningLateBehindABusyMainThreadStillEndsInTheToast() {
        sCallbacks.onActivityResumed(host);
        sCallbacks.onActivityPaused(host);
        sCallbacks.onActivityResumed(sheet);
        MobileSnackbar.show(host, TEXT, "View", () -> { });
        sCallbacks.onActivityPaused(sheet);

        // The main thread is blocked past the message's age; the host's resume, queued before the
        // fallback Toast's time, runs first when it frees up.
        ShadowSystemClock.advanceBy(Duration.ofMillis(3_500));
        sCallbacks.onActivityResumed(host);
        idle(0);

        assertEquals(TEXT, ShadowToast.getTextOfLatestToast());
    }

    @Test
    public void aMessageRewordedWhileWaitingStillReachesTheUnpausedScreen() {
        sCallbacks.onActivityResumed(host);
        sCallbacks.onActivityResumed(sheet);
        MobileSnackbar.show(host, TEXT, "View", () -> { });
        sCallbacks.onActivityPaused(sheet);
        idle(100);
        MobileSnackbar.replaceText(TEXT, DONE); // a small file finished inside the 250 ms
        idle(400);

        assertEquals(1, countShown(DONE));
        assertEquals(0, countShown(TEXT));
    }

    @Test
    public void aMessageRewordedWhileWaitingStillEndsInItsToast() {
        sCallbacks.onActivityResumed(host);
        sCallbacks.onActivityResumed(sheet);
        MobileSnackbar.show(host, TEXT, "View", () -> { });
        MobileSnackbar.replaceText(TEXT, DONE);
        sCallbacks.onActivityPaused(sheet);
        sCallbacks.onActivityPaused(host);
        sCallbacks.onActivityStopped(host);
        idle(2_000);

        assertEquals(DONE, ShadowToast.getTextOfLatestToast());
    }

    @Test
    public void aMessageRewordedBeforeItsFrameShowsTheNewWords() {
        sCallbacks.onActivityResumed(host);
        sCallbacks.onActivityPaused(host);
        sCallbacks.onActivityResumed(sheet);
        MobileSnackbar.show(host, TEXT, "View", () -> { });
        sCallbacks.onActivityPaused(sheet);
        sCallbacks.onActivityResumed(host); // handed over; drawn on the next frame
        MobileSnackbar.replaceText(TEXT, DONE);
        idle(400);

        assertEquals(1, countShown(DONE));
    }

    @Test
    public void quickNoticeUsesThreeSecondsAndSharesTheStandardBackground() {
        sCallbacks.onActivityResumed(host);
        Snackbar notice = MobileSnackbar.showTransient(host, "Added to Watch later", "Undo", () -> { });
        assertEquals(3_000, notice.getDuration());
        int backgroundAlpha = notice.getView().getBackground().getAlpha();
        notice.dismiss();
        MobileSnackbar.show(host, TEXT, null, null);
        idle(400);
        ViewGroup content = host.findViewById(android.R.id.content);
        View standard = content.findViewById(com.google.android.material.R.id.snackbar_text);
        while (standard.getParent() != content) standard = (View) standard.getParent();
        assertEquals(standard.getBackground().getAlpha(), backgroundAlpha);
        assertEquals(1f, notice.getView().getAlpha(), 0f);
        notice.dismiss();
    }

    @Test
    public void quickNoticeOffersUndoWithoutRequiringIt() {
        sCallbacks.onActivityResumed(host);
        AtomicInteger undos = new AtomicInteger();
        Snackbar notice = MobileSnackbar.showTransient(host, "Added to Watch later", "Undo", undos::incrementAndGet);
        idle(400);
        assertEquals(0, undos.get());
        assertTrue(notice.getView().findViewById(com.google.android.material.R.id.snackbar_action).performClick());
        assertEquals(1, undos.get());
        notice.dismiss();
    }

    @Test
    public void quickNoticeDoesNotBecomeAnUnwantedSystemToastInTheBackground() {
        sCallbacks.onActivityResumed(host);
        sCallbacks.onActivityPaused(host);
        assertNull(MobileSnackbar.showTransient(host, "Added to Watch later", "Undo", () -> { }));
        idle(5_000);
        assertNull(ShadowToast.getTextOfLatestToast());
    }

    @Test
    public void quickNoticeIgnoresAppNavigationAndMiniPlayer() {
        ViewGroup content = host.findViewById(android.R.id.content);
        View player = new View(host);
        player.setId(R.id.mobile_mini_player);
        content.addView(player, new ViewGroup.LayoutParams(180, 102));
        View navigation = new View(host);
        navigation.setId(R.id.mobile_bottom_nav);
        content.addView(navigation, new ViewGroup.LayoutParams(400, 56));
        sCallbacks.onActivityResumed(host);
        Snackbar notice = MobileSnackbar.showTransient(host, "Added to Watch later", "Undo", () -> { });
        assertNull(notice.getAnchorView());
        notice.dismiss();
    }

    @Test
    public void sharedMessagesRetainSystemFallbackWithoutAForegroundScreen() {
        com.liskovsoft.sharedutils.helpers.MessageHelpers.showMessage(host, TEXT);
        idle(400);
        assertEquals(TEXT, ShadowToast.getTextOfLatestToast());
        assertEquals(0, countShown(TEXT));
    }

    @Test
    @Config(qualifiers = "w400dp-h800dp-mdpi")
    public void noticeMovesAboveAnEdgeButtonAndFallsBackWhenTheCardIsRebound() {
        ViewGroup content = host.findViewById(android.R.id.content);
        View button = new View(host);
        content.addView(button, new android.widget.FrameLayout.LayoutParams(48, 48));
        MobileSnackbar.bindAnchor(button, "first");
        sCallbacks.onActivityResumed(host);
        Snackbar notice = MobileSnackbar.showTransient(host, TEXT, null, null,
                MobileSnackbar.anchor(button), Snackbar.LENGTH_INDEFINITE);
        idle(400);
        View bar = notice.getView();
        assertEquals(4, bar.getTop() - button.getBottom());

        button.setTranslationY(content.getHeight() - button.getHeight());
        idle(200);
        assertEquals(4, (int) button.getY() - bar.getBottom());

        MobileSnackbar.bindAnchor(button, "second");
        button.setTranslationY(0);
        idle(200);
        assertEquals(12, content.getHeight() - bar.getBottom());
        notice.dismiss();
    }

    @Test
    @Config(qualifiers = "w320dp-h800dp-mdpi")
    public void operationKeepsTheSameNoticeAndStartsUndoTimeOnConfirmation() {
        assertAnchoredOperationResultLayout(false);
        assertAnchoredOperationResultLayout(true);
    }

    private void assertAnchoredOperationResultLayout(boolean anchorAtBottom) {
        ViewGroup content = host.findViewById(android.R.id.content);
        View button = new View(host);
        content.addView(button, new android.widget.FrameLayout.LayoutParams(48, 48));
        idle(16);
        assertTrue(content.getHeight() > button.getHeight());
        button.setTranslationY(anchorAtBottom ? content.getHeight() - button.getHeight() : 0);
        sCallbacks.onActivityResumed(host);
        String progressText = host.getString(R.string.mobile_watch_later_adding);
        String resultText = "Added to Watch later.\nThis video is available in your saved playlist now and can be returned to the list with Undo.";
        String normalizedResultText = resultText.replace('\n', ' ');
        String undoText = host.getString(R.string.mobile_undo);
        MobileSnackbar.Operation progress = MobileSnackbar.startOperation(host, progressText,
                MobileSnackbar.anchor(button));
        idle(400);

        TextView message = content.findViewById(com.google.android.material.R.id.snackbar_text);
        View snackbarView = message;
        while (snackbarView.getParent() != content) snackbarView = (View) snackbarView.getParent();
        final View bar = snackbarView;
        int progressWidth = bar.getWidth();
        int progressHeight = bar.getHeight();
        int[] firstResult = {0, 0, 0, 0, 0, 0, 0, 0};
        ViewTreeObserver.OnPreDrawListener captureFirstResult = () -> {
            if (firstResult[0] == 0
                    && message.getText().toString().replace('\n', ' ').equals(normalizedResultText)) {
                firstResult[0] = 1;
                firstResult[1] = bar.getWidth();
                firstResult[2] = bar.getHeight();
                int buttonTop = Math.round(button.getY());
                int buttonBottom = buttonTop + button.getHeight();
                boolean above = bar.getBottom() <= buttonTop;
                firstResult[3] = above ? buttonTop - bar.getBottom() : bar.getTop() - buttonBottom;
                firstResult[4] = above ? 1 : 0;
                firstResult[5] = Math.round(bar.getTranslationY());
                firstResult[6] = bar.getVisibility();
                firstResult[7] = Math.round(bar.getAlpha() * 1000);
            }
            return true;
        };
        content.getViewTreeObserver().addOnPreDrawListener(captureFirstResult);

        AtomicInteger undos = new AtomicInteger();
        progress.complete(resultText, undoText, undos::incrementAndGet);
        assertEquals("the same visible notice stays attached during completion", View.VISIBLE,
                bar.getVisibility());
        idle(3_000);
        content.getViewTreeObserver().removeOnPreDrawListener(captureFirstResult);

        assertEquals("the result reuses the operation notice", message,
                content.findViewById(com.google.android.material.R.id.snackbar_text));
        assertEquals(normalizedResultText, message.getText().toString().replace('\n', ' '));
        assertEquals("the first drawn result has final geometry", 1, firstResult[0]);
        assertTrue("result width changes", progressWidth != firstResult[1]);
        assertTrue("result height changes", progressHeight != firstResult[2]);
        assertEquals(4, firstResult[3]);
        assertEquals(anchorAtBottom ? 1 : 0, firstResult[4]);
        assertEquals("the visible notice does not re-enter from an animation", 0, firstResult[5]);
        assertEquals(View.VISIBLE, firstResult[6]);
        assertEquals(1000, firstResult[7]);
        assertTrue(content.findViewById(com.google.android.material.R.id.snackbar_action).performClick());
        assertEquals(1, undos.get());
        progress.dismiss();
        idle(400);
        content.removeView(button);
    }

    @Test
    public void operationResultFollowsTheNewForegroundActivity() {
        sCallbacks.onActivityResumed(host);
        ViewGroup content = host.findViewById(android.R.id.content);
        View button = new View(host);
        content.addView(button, new android.widget.FrameLayout.LayoutParams(48, 48));
        MobileSnackbar.Operation progress = MobileSnackbar.startOperation(host, TEXT, MobileSnackbar.anchor(button));
        idle(400);
        assertEquals(1, countShown(TEXT));

        Activity next = Robolectric.buildActivity(Activity.class).setup().get();
        next.setTheme(R.style.Theme_NewTube);
        sCallbacks.onActivityPaused(host);
        sCallbacks.onActivityResumed(next);
        try {
            AtomicInteger undos = new AtomicInteger();
            progress.complete(DONE, "Undo", undos::incrementAndGet);
            idle(400);
            assertEquals(0, countShown(TEXT));
            assertEquals(0, countShown(DONE));
            assertEquals(1, count(next.findViewById(android.R.id.content), DONE));
            idle(3_000);
            assertTrue(next.findViewById(com.google.android.material.R.id.snackbar_action).performClick());
            assertEquals(1, undos.get());
        } finally {
            sCallbacks.onActivityPaused(next);
            sCallbacks.onActivityStopped(next);
            next.finish();
        }
    }

    @Test
    public void operationResultUsesToastAfterTheAppGoesToBackground() {
        sCallbacks.onActivityResumed(host);
        MobileSnackbar.Operation progress = MobileSnackbar.startOperation(host, TEXT);
        idle(400);
        assertEquals(1, countShown(TEXT));

        sCallbacks.onActivityPaused(host);
        sCallbacks.onActivityStopped(host);
        progress.complete(DONE, null, null);
        idle(2_000);

        assertEquals(0, countShown(TEXT));
        assertEquals(0, countShown(DONE));
        assertEquals(DONE, ShadowToast.getTextOfLatestToast());
    }

    @Test
    @Config(qualifiers = "ru-rRU-w320dp-h800dp-mdpi")
    @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    public void compactWatchLaterAndBalancedRussianNoticeFitTheSurface() {
        assertEquals("ru-RU", host.getResources().getConfiguration().getLocales().get(0).toLanguageTag());
        AtomicInteger undos = new AtomicInteger();
        View bar = measureNotice(host.getText(R.string.mobile_watch_later_added),
                host.getText(R.string.mobile_undo), undos::incrementAndGet);
        TextView text = bar.findViewById(com.google.android.material.R.id.snackbar_text);
        View action = bar.findViewById(com.google.android.material.R.id.snackbar_action);
        assertEquals(1, text.getLineCount());
        assertTrue(bar.getWidth() < 256);
        assertTrue(action.performClick());
        assertEquals(1, undos.get());

        View stacked = measureNotice("Готово", "Вернуть видео в список просмотра", undos::incrementAndGet);
        TextView stackedText = stacked.findViewById(com.google.android.material.R.id.snackbar_text);
        TextView stackedAction = stacked.findViewById(com.google.android.material.R.id.snackbar_action);
        assertEquals(1, stackedText.getLineCount());
        assertEquals(0, stackedAction.getLayout().getEllipsisCount(stackedAction.getLineCount() - 1));
        assertTrue(stackedAction.getTop() >= stackedText.getBottom());

        View balancedBar = measureNotice("Режим подкаста. Ролики воспроизводятся без видео", null, null);
        TextView balancedText = balancedBar.findViewById(com.google.android.material.R.id.snackbar_text);
        assertEquals(2, balancedText.getLineCount());
        assertTrue(balancedBar.getWidth() < 256);
        android.text.Layout layout = balancedText.getLayout();
        assertTrue(Math.abs(layout.getLineWidth(0) - layout.getLineWidth(1)) < 55);
        assertEquals("Режим подкаста. Ролики воспроизводятся без видео",
                balancedText.getText().toString().replace('\n', ' '));
        ((ViewGroup) balancedBar.getParent()).removeView(balancedBar);
    }

    private View measureNotice(CharSequence text, CharSequence action, Runnable onAction) {
        ViewGroup content = host.findViewById(android.R.id.content);
        content.removeAllViews();
        // Match the Russian fixture's 320 dp mdpi window before configuring the production view.
        int width = View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.EXACTLY);
        int height = View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY);
        content.measure(width, height);
        content.layout(0, 0, 320, 800);

        Snackbar snackbar = MobileSnackbar.configureNotice(host, content, text, action, onAction,
                Snackbar.LENGTH_INDEFINITE, null);
        View bar = snackbar.getView();
        content.addView(bar);
        content.measure(width, height);
        content.layout(0, 0, 320, 800);
        if (bar.isLayoutRequested()) {
            content.measure(width, height);
            content.layout(0, 0, 320, 800);
        }
        assertEquals(content, bar.getParent());
        assertTrue(bar.getWidth() > 0);
        return bar;
    }

    private void idle(long ms) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms));
    }

    private int countShown(String text) {
        return count(host.findViewById(android.R.id.content), text);
    }

    private static int count(View view, String text) {
        if (view instanceof TextView && text.contentEquals(((TextView) view).getText())
                && view.isShown()) {
            return 1;
        }
        int n = 0;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                n += count(group.getChildAt(i), text);
            }
        }
        return n;
    }
}
