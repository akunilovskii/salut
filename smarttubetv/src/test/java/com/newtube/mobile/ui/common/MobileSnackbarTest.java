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
    public void sharedMessagesUseTheSameBottomAnchorAsQuickNotices() {
        ViewGroup content = host.findViewById(android.R.id.content);
        View player = new View(host);
        player.setId(R.id.mobile_mini_player);
        content.addView(player, new ViewGroup.LayoutParams(180, 102));
        View navigation = new View(host);
        navigation.setId(R.id.mobile_bottom_nav);
        content.addView(navigation, new ViewGroup.LayoutParams(400, 56));
        sCallbacks.onActivityResumed(host);
        com.liskovsoft.sharedutils.helpers.MessageHelpers.showMessage(host, TEXT);
        idle(400);
        assertEquals(1, countShown(TEXT));
        assertNull(ShadowToast.getTextOfLatestToast());
        try {
            java.lang.reflect.Field field = MobileSnackbar.class.getDeclaredField("sLast");
            field.setAccessible(true);
            Snackbar notice = (Snackbar) ((java.lang.ref.WeakReference<?>) field.get(null)).get();
            assertNull(notice.getAnchorView());
            notice.dismiss();
        } catch (ReflectiveOperationException error) {
            throw new AssertionError(error);
        }
    }

    @Test
    public void sharedMessagesRetainSystemFallbackWithoutAForegroundScreen() {
        com.liskovsoft.sharedutils.helpers.MessageHelpers.showMessage(host, TEXT);
        idle(400);
        assertEquals(TEXT, ShadowToast.getTextOfLatestToast());
        assertEquals(0, countShown(TEXT));
    }

    @Test
    public void systemInsetsDoNotAccumulateOnTheAlreadyInsetPhoneHost() {
        ViewGroup content = host.findViewById(android.R.id.content);
        content.setPadding(0, 24, 0, 32);
        sCallbacks.onActivityResumed(host);
        Snackbar notice = MobileSnackbar.showTransient(host, TEXT, null, null);
        androidx.core.view.WindowInsetsCompat insets = new androidx.core.view.WindowInsetsCompat.Builder()
                .setInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars(),
                        androidx.core.graphics.Insets.of(0, 24, 0, 32)).build();
        androidx.core.view.ViewCompat.dispatchApplyWindowInsets(notice.getView(), insets);
        idle(400);
        ViewGroup.MarginLayoutParams margins = (ViewGroup.MarginLayoutParams) notice.getView().getLayoutParams();
        float density = host.getResources().getDisplayMetrics().density;
        assertEquals(Math.round(12 * density), margins.bottomMargin);
        int available = content.getWidth() - content.getPaddingLeft() - content.getPaddingRight();
        assertTrue(margins.width < Math.round(available * 0.8f));
        assertEquals((available - margins.width) / 2, margins.leftMargin);
        assertEquals((available - margins.width + 1) / 2, margins.rightMargin);
        notice.dismiss();
    }

    @Test
    public void widthTracksHostResizeAndLongTextRetainsItsAction() {
        ViewGroup content = host.findViewById(android.R.id.content);
        // Deliberately exceed the decor bounds: a resize must not turn the negative
        // remaining space into a phantom system inset and shrink the notice.
        content.layout(0, 0, 1000, 800);
        sCallbacks.onActivityResumed(host);
        AtomicInteger actions = new AtomicInteger();
        Snackbar notice = MobileSnackbar.showTransient(host,
                "A long notification that must wrap rather than hiding its action or truncating text",
                "Sign in", actions::incrementAndGet);
        ViewGroup.MarginLayoutParams params = (ViewGroup.MarginLayoutParams) notice.getView().getLayoutParams();
        assertTrue(params.width < 800);
        assertEquals((1000 - params.width) / 2, params.leftMargin);
        assertEquals((1000 - params.width + 1) / 2, params.rightMargin);
        int gap = Math.round(12 * host.getResources().getDisplayMetrics().density);
        assertEquals(gap, params.bottomMargin);
        content.layout(0, 0, 600, 800);
        params = (ViewGroup.MarginLayoutParams) notice.getView().getLayoutParams();
        assertTrue(params.width <= 480);
        assertEquals((600 - params.width) / 2, params.leftMargin);
        assertEquals((600 - params.width + 1) / 2, params.rightMargin);
        assertEquals(gap, params.bottomMargin);
        TextView text = notice.getView().findViewById(com.google.android.material.R.id.snackbar_text);
        assertEquals(Integer.MAX_VALUE, text.getMaxLines());
        assertNull(text.getEllipsize());
        assertTrue(notice.getView().findViewById(com.google.android.material.R.id.snackbar_action).performClick());
        assertEquals(1, actions.get());
        notice.dismiss();
    }

    @Test
    @Config(qualifiers = "w600dp-h1000dp-mdpi")
    @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    public void renderedNoticeWrapsAndKeepsActionInsideBoundsAfterResize() {
        ViewGroup content = host.findViewById(android.R.id.content);
        sCallbacks.onActivityResumed(host);
        AtomicInteger actions = new AtomicInteger();
        String message = "A long notification must remain completely readable when the window "
                + "becomes narrower. The sign in action must stay visible below this wrapped text, "
                + "inside the notification, and respond to a touch after the window is resized.";
        Snackbar notice = MobileSnackbar.showTransient(host, message, "Sign in", actions::incrementAndGet);
        idle(400); // attach and finish the entrance animation, not the three-second lifetime
        assertEquals(content, notice.getView().getParent());
        assertRenderedNotice(content, notice, 500, 700);
        TextView scaled = notice.getView().findViewById(com.google.android.material.R.id.snackbar_text);
        scaled.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, scaled.getTextSize() * 1.5f);
        content.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        assertRenderedNotice(content, notice, 300, 700);

        View action = notice.getView().findViewById(com.google.android.material.R.id.snackbar_action);
        android.graphics.Rect target = boundsIn(content, action);
        long time = android.os.SystemClock.uptimeMillis();
        android.view.MotionEvent down = android.view.MotionEvent.obtain(time, time,
                android.view.MotionEvent.ACTION_DOWN, target.exactCenterX(), target.exactCenterY(), 0);
        android.view.MotionEvent up = android.view.MotionEvent.obtain(time, time + 50,
                android.view.MotionEvent.ACTION_UP, target.exactCenterX(), target.exactCenterY(), 0);
        try {
            assertTrue(content.dispatchTouchEvent(down));
            assertTrue(content.dispatchTouchEvent(up));
            shadowOf(Looper.getMainLooper()).idle();
            assertEquals(1, actions.get());
        } finally {
            down.recycle();
            up.recycle();
            notice.dismiss();
        }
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
    public void operationKeepsTheSameNoticeAndStartsUndoTimeOnConfirmation() {
        sCallbacks.onActivityResumed(host);
        MobileSnackbar.Operation progress = MobileSnackbar.startOperation(host, TEXT);
        idle(5_000);
        ViewGroup content = host.findViewById(android.R.id.content);
        TextView message = content.findViewById(com.google.android.material.R.id.snackbar_text);
        assertEquals(TEXT, message.getText().toString());

        AtomicInteger undos = new AtomicInteger();
        progress.complete(DONE, "Undo", undos::incrementAndGet);
        idle(3_000);
        assertEquals(message, content.findViewById(com.google.android.material.R.id.snackbar_text));
        assertEquals(DONE, message.getText().toString());
        assertTrue(content.findViewById(com.google.android.material.R.id.snackbar_action).performClick());
        assertEquals(1, undos.get());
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
        sCallbacks.onActivityResumed(host);
        AtomicInteger undos = new AtomicInteger();
        Snackbar notice = MobileSnackbar.showTransient(host,
                host.getText(R.string.mobile_watch_later_added), host.getText(R.string.mobile_undo),
                undos::incrementAndGet);
        idle(400);
        View bar = notice.getView();
        TextView text = bar.findViewById(com.google.android.material.R.id.snackbar_text);
        View action = bar.findViewById(com.google.android.material.R.id.snackbar_action);
        assertEquals(1, text.getLineCount());
        assertTrue(bar.getWidth() < 256);
        assertTrue(action.performClick());
        assertEquals(1, undos.get());

        Snackbar stacked = MobileSnackbar.showTransient(host, "Готово",
                "Вернуть видео в список просмотра", undos::incrementAndGet);
        idle(400);
        TextView stackedText = stacked.getView().findViewById(com.google.android.material.R.id.snackbar_text);
        TextView stackedAction = stacked.getView().findViewById(com.google.android.material.R.id.snackbar_action);
        assertEquals(1, stackedText.getLineCount());
        assertEquals(0, stackedAction.getLayout().getEllipsisCount(stackedAction.getLineCount() - 1));
        assertTrue(stackedAction.getTop() >= stackedText.getBottom());
        stacked.dismiss();

        Snackbar balanced = MobileSnackbar.showTransient(host,
                "Режим подкаста. Ролики воспроизводятся без видео", null, null);
        idle(400);
        View balancedBar = balanced.getView();
        TextView balancedText = balancedBar.findViewById(com.google.android.material.R.id.snackbar_text);
        assertEquals(2, balancedText.getLineCount());
        assertTrue(balancedBar.getWidth() < 256);
        android.text.Layout layout = balancedText.getLayout();
        assertTrue(Math.abs(layout.getLineWidth(0) - layout.getLineWidth(1)) < 55);
        assertEquals("Режим подкаста. Ролики воспроизводятся без видео",
                balancedText.getText().toString().replace('\n', ' '));
        balanced.dismiss();
    }

    private void assertRenderedNotice(ViewGroup content, Snackbar notice, int width, int height) {
        // Resize the window so ViewRootImpl handles layout requests from the host's layout listener.
        host.getWindow().setLayout(width, height);
        idle(100);
        assertEquals("resized content width", width, content.getWidth());
        assertEquals("resized content height", height, content.getHeight());
        View bar = notice.getView();
        int available = width - content.getPaddingLeft() - content.getPaddingRight();
        assertTrue(bar.getMeasuredWidth() <= Math.round(available * 0.8f));
        assertEquals(bar.getMeasuredWidth(), bar.getWidth());
        assertEquals(content.getPaddingLeft() + (available - bar.getWidth()) / 2, bar.getLeft());
        assertEquals(height - content.getPaddingBottom() - 12, bar.getBottom());
        assertTrue(bar.isShown());
        assertEquals(1f, bar.getAlpha(), 0f);
        assertEquals(0f, bar.getTranslationY(), 0f);

        TextView text = bar.findViewById(com.google.android.material.R.id.snackbar_text);
        View action = bar.findViewById(com.google.android.material.R.id.snackbar_action);
        assertTrue("message wraps", text.getLineCount() > 1);
        assertEquals("the final line includes the entire message", text.length(),
                text.getLayout().getLineEnd(text.getLineCount() - 1));
        assertEquals(0, text.getLayout().getEllipsisCount(text.getLineCount() - 1));
        assertTrue("all text lines fit vertically", text.getHeight() >= text.getLayout().getHeight()
                + text.getCompoundPaddingTop() + text.getCompoundPaddingBottom());
        android.graphics.Rect barBounds = boundsIn(content, bar);
        android.graphics.Rect textBounds = boundsIn(content, text);
        android.graphics.Rect actionBounds = boundsIn(content, action);
        assertTrue(barBounds.contains(textBounds));
        assertTrue(barBounds.contains(actionBounds));
        assertTrue("action stacks below wrapped text", actionBounds.top >= textBounds.bottom);
        assertTrue(action.isShown());
        assertTrue(action.isEnabled());
        assertTrue(action.isClickable());
        android.graphics.Rect visible = new android.graphics.Rect();
        assertTrue(action.getGlobalVisibleRect(visible));
        assertEquals("action is not horizontally clipped", action.getWidth(), visible.width());
        assertEquals("action is not vertically clipped", action.getHeight(), visible.height());
    }

    private static android.graphics.Rect boundsIn(ViewGroup parent, View child) {
        android.graphics.Rect bounds = new android.graphics.Rect();
        child.getDrawingRect(bounds);
        parent.offsetDescendantRectToMyCoords(child, bounds);
        return bounds;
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
