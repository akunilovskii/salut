package com.newtube.mobile.ui.common;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.content.ContextWrapper;
import android.graphics.Rect;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.Editable;
import android.text.Layout;
import android.text.SpannableStringBuilder;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.google.android.material.snackbar.Snackbar;
import com.liskovsoft.sharedutils.helpers.MessageHelpers;
import com.liskovsoft.smartyoutubetv2.tv.R;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.dialogs.menu.BaseMenuPresenter;
import com.newtube.mobile.ui.dialog.MobileAppDialogActivity;
import com.newtube.mobile.ui.update.MobileUpdateActivity;

import java.lang.ref.WeakReference;

/**
 * NEWTUBE(snackbar): the app's confirmation line - a Snackbar on the screen the person is
 * looking at, with an optional action ("Sign in", "Undo", "View"). Replaces system Toasts at the
 * phone's own call sites: a Toast is drawn by the system in the system's theme (a pale bubble with
 * the launcher icon over the dark app), cannot carry an action, and got covered by/covered the
 * sheets it confirmed.
 *
 * <p>{@link #show(Context, CharSequence, CharSequence, Runnable)} works from any context: it posts
 * on the activity in front, and when that is a menu sheet that is closing (the tap that started a
 * download also dismissed the sheet) it waits for the screen underneath to resume - or, when that
 * screen was never paused behind the sheet, shows there once the sheet is gone. With no screen in
 * front at all (backgrounded) it falls back to the old Toast; a message is never dropped.</p>
 */
public final class MobileSnackbar {
    private static final long PENDING_MAX_AGE_MS = 3_000;
    private static final long FALLBACK_TOAST_MS = 1_500;
    /** Long enough to read and reach the action (Material: 4-10 s for a snackbar with an action). */
    private static final int ACTION_DURATION_MS = 4_000;
    private static final int PLAIN_DURATION_MS = 2_750;
    /**
     * A notice the person didn't just cause with a tap (an update finished downloading, the app was
     * updated): they may be looking elsewhere, so it stays longer (Material: up to 10 s).
     */
    public static final int NOTICE_DURATION_MS = 8_000;

    private static boolean sInstalled;
    @Nullable private static WeakReference<Activity> sResumed;
    /**
     * The last screen that could host a Snackbar and is still started (visible) - the one under a
     * menu sheet. Unlike {@link #sResumed} it survives the screen being paused behind the sheet.
     */
    @Nullable private static WeakReference<Activity> sHost;
    /** {@link #sHost} was paused (it will resume, and take the message then). */
    private static boolean sHostPaused;
    @Nullable private static Pending sPending;
    /** Handed to a screen and drawn on its next frame; {@link #replaceText} can still reword it. */
    @Nullable private static Pending sPosted;
    private static final long HOST_FALLBACK_MS = 250;
    /** The Snackbar last shown, and its text - see {@link #replaceText}. */
    @Nullable private static WeakReference<Snackbar> sLast;
    @Nullable private static CharSequence sLastText;

    @Nullable private static Anchor sActionAnchor;
    @Nullable private static Anchor sOpeningMenu;
    @Nullable private static Anchor sMenuAnchor;

    /** Invalidates notices when a RecyclerView button is rebound to a different item. */
    public static void bindAnchor(View button, @Nullable Object item) {
        if (button != null) button.setTag(R.id.mobile_notice_anchor_item, item);
    }

    public static final class Anchor {
        private final WeakReference<View> mButton;
        private final Object mItem;

        private Anchor(View button) {
            mButton = new WeakReference<>(button);
            mItem = button.getTag(R.id.mobile_notice_anchor_item);
        }

        private boolean boundsIn(View host, Rect bounds) {
            View button = mButton.get();
            if (button == null || !button.isAttachedToWindow() || !button.isShown()
                    || button.getRootView() != host.getRootView()
                    || button.getTag(R.id.mobile_notice_anchor_item) != mItem
                    || !button.getGlobalVisibleRect(bounds)) {
                return false;
            }
            int[] location = new int[2];
            host.getLocationInWindow(location);
            bounds.offset(-location[0], -location[1]);
            return true;
        }
    }

    public static Anchor anchor(View button) {
        return new Anchor(button);
    }

    @Nullable
    public static Anchor currentAnchor() {
        if (Looper.myLooper() != Looper.getMainLooper()) return null;
        Activity front = sResumed != null ? sResumed.get() : null;
        return sActionAnchor != null ? sActionAnchor : isOverlay(front) ? sMenuAnchor : null;
    }

    public static void withAnchor(@Nullable Anchor anchor, Runnable action) {
        Anchor previous = sActionAnchor;
        sActionAnchor = anchor;
        try {
            action.run();
        } finally {
            sActionAnchor = previous;
        }
    }

    public static void openMenu(View button, Runnable open) {
        Anchor anchor = anchor(button);
        sOpeningMenu = anchor;
        withAnchor(anchor, open);
        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            if (sOpeningMenu == anchor) sOpeningMenu = null;
        }, PENDING_MAX_AGE_MS);
    }

    private MobileSnackbar() {
    }

    /** Idempotent; called from MobileActivity.onCreate so the first screen is already tracked. */
    public static void install(@NonNull Application application) {
        if (sInstalled) {
            return;
        }
        sInstalled = true;
        MessageHelpers.setMessageSink((context, message, isLong) -> {
            Activity front = sResumed != null ? sResumed.get() : null;
            if (!canHost(front) && !isOverlay(front)) return false;
            show(context, message, null, null, isLong ? 3_500 : 2_000);
            return true;
        });
        BaseMenuPresenter.setConfirmationSink(MobileSnackbar::show);
        BaseMenuPresenter.setOperationSink((context, message) -> {
            Operation notice = startOperation(context, message);
            return notice::complete;
        });
        application.registerActivityLifecycleCallbacks(new Application.ActivityLifecycleCallbacks() {
            @Override
            public void onActivityResumed(@NonNull Activity activity) {
                sResumed = new WeakReference<>(activity);
                if (isOverlay(activity) && sOpeningMenu != null) {
                    sMenuAnchor = sOpeningMenu;
                    sOpeningMenu = null;
                }
                if (canHost(activity)) {
                    sOpeningMenu = null;
                    sMenuAnchor = null;
                    sHost = new WeakReference<>(activity);
                    sHostPaused = false;
                    deliverPending(activity);
                }
            }

            @Override
            public void onActivityPaused(@NonNull Activity activity) {
                if (sResumed != null && sResumed.get() == activity) {
                    sResumed = null;
                }
                if (sHost != null && sHost.get() == activity) {
                    sHostPaused = true;
                }
                if (isOverlay(activity) && sPending != null) {
                    deliverToUnpausedHostLater(sPending);
                }
            }

            @Override
            public void onActivityCreated(@NonNull Activity activity, @Nullable Bundle savedInstanceState) {
            }

            @Override
            public void onActivityStarted(@NonNull Activity activity) {
            }

            @Override
            public void onActivityStopped(@NonNull Activity activity) {
                if (sHost != null && sHost.get() == activity) {
                    sHost = null;
                }
            }

            @Override
            public void onActivitySaveInstanceState(@NonNull Activity activity, @NonNull Bundle outState) {
            }

            @Override
            public void onActivityDestroyed(@NonNull Activity activity) {
            }
        });
    }

    /**
     * A menu sheet going away normally resumes the screen under it, which then takes the waiting
     * message (onActivityResumed). But a screen can stay RESUMED behind a translucent sheet - on
     * the Pixel (Android 17) the watch page did - and then gets no such callback: the message waited
     * for nothing and ended as the fallback Toast (the watch page's "Download started" with its
     * View). So shortly after, if the screen under the sheet was never paused and the sheet is
     * gone (or going), show it there.
     */
    private static void deliverToUnpausedHostLater(Pending pending) {
        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            if (sPending != pending || sHostPaused) {
                return;
            }
            Activity host = sHost != null ? sHost.get() : null;
            Activity front = sResumed != null ? sResumed.get() : null;
            boolean sheetStillOpen = isOverlay(front) && !front.isFinishing();
            if (host != null && canHost(host) && !sheetStillOpen) {
                deliverPending(host);
            }
        }, HOST_FALLBACK_MS);
    }

    /** Show the waiting message (if any, and still fresh) on {@code host}, from its next frame. */
    private static void deliverPending(Activity host) {
        Pending pending = sPending;
        if (pending == null) {
            return;
        }
        if (SystemClock.uptimeMillis() - pending.enqueuedAtMs > PENDING_MAX_AGE_MS) {
            // Too late for this screen. Leave it waiting: while it is still sPending, its fallback
            // Toast has not run yet (that clears it), so the Toast still comes and nothing is lost.
            // Reached when the main thread was busy for seconds - a resume queued before the
            // Toast's time but run after this age used to drop the message silently.
            return;
        }
        sPending = null;
        sPosted = pending;
        // Next frame, not now: onActivityResumed runs inside super.onResume(), before the screen's
        // own onResume has re-shown what the Snackbar anchors above (Browse re-attaches its
        // mini-player card there).
        host.getWindow().getDecorView().post(() -> {
            if (sPosted == pending) {
                sPosted = null;
            }
            if (!pending.dismissed && canHost(host)) {
                display(host, pending);
            }
        });
    }

    public static void show(Context context, int textRes) {
        show(context, context.getString(textRes), null, null);
    }

    public static void show(Context context, CharSequence text, @Nullable CharSequence action,
                            @Nullable Runnable onAction) {
        show(context, text, action, onAction, 0);
    }

    /** @param durationMs 0 = the default for a message with/without an action */
    public static void show(Context context, CharSequence text, @Nullable CharSequence action,
                            @Nullable Runnable onAction, int durationMs) {
        show(context, text, action, onAction, durationMs, currentAnchor());
    }

    public static void show(Context context, CharSequence text, @Nullable CharSequence action,
                            @Nullable Runnable onAction, int durationMs, @Nullable Anchor anchor) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            Context application = context.getApplicationContext();
            new Handler(Looper.getMainLooper()).post(() -> show(application, text, action, onAction, durationMs, anchor));
            return;
        }
        deliver(context, new Pending(text, action, onAction, durationMs, anchor));
    }

    private static void deliver(Context context, Pending pending) {
        Activity front = sResumed != null ? sResumed.get() : null;
        if (canHost(front)) {
            display(front, pending);
            return;
        }
        // A menu sheet in front (usually closing because of this very tap), or between two screens:
        // the screen that resumes next takes the message. Nothing resumes (app in the background):
        // the old Toast, so the message is never lost.
        pending.enqueuedAtMs = SystemClock.uptimeMillis();
        sPending = pending;
        deliverToUnpausedHostLater(pending);
        Context app = context.getApplicationContext();
        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            if (sPending == pending) {
                sPending = null;
                if (pending.durationMs != Snackbar.LENGTH_INDEFINITE) {
                    MessageHelpers.showToast(app, pending.text.toString(), false);
                }
            }
        }, FALLBACK_TOAST_MS);
    }

    private static void display(Activity activity, Pending pending) {
        pending.host = new WeakReference<>(activity);
        pending.bar = make(activity, pending.text, pending.action, pending.onAction,
                pending.durationMs, pending.anchor, pending);
    }

    /** Begins an operation initiated by a phone control, including one in a closing menu. */
    public static Operation startOperation(Context context, CharSequence text) {
        return startOperation(context, text, currentAnchor());
    }

    public static Operation startOperation(Context context, CharSequence text, @Nullable Anchor anchor) {
        Pending pending = new Pending(text, null, null, Snackbar.LENGTH_INDEFINITE, anchor);
        deliver(context, pending);
        return new Operation(context.getApplicationContext(), pending);
    }

    public static final class Operation {
        private final Context mContext;
        private final Pending mPending;

        private Operation(Context context, Pending pending) {
            mContext = context;
            mPending = pending;
        }

        public void dismiss() {
            if (sPending == mPending) sPending = null;
            if (sPosted == mPending) sPosted = null;
            mPending.dismissed = true;
            if (mPending.bar != null) mPending.bar.dismiss();
        }

        public void complete(CharSequence text, @Nullable CharSequence action, @Nullable Runnable onAction) {
            if (Looper.myLooper() != Looper.getMainLooper()) {
                new Handler(Looper.getMainLooper()).post(() -> complete(text, action, onAction));
                return;
            }
            if (mPending.dismissed) return;
            mPending.text = text;
            mPending.action = action;
            mPending.onAction = onAction;
            mPending.durationMs = action == null ? PLAIN_DURATION_MS : ACTION_DURATION_MS;
            Activity host = mPending.host != null ? mPending.host.get() : null;
            Activity front = sResumed != null ? sResumed.get() : null;
            if (mPending.bar != null && mPending.bar.isShownOrQueued()
                    && host == front && canHost(host)) {
                mPending.awaitAnchorPosition();
                finishTransient(mPending.bar, text, action,
                        onAction == null ? null : () -> withAnchor(mPending.anchor, onAction));
            } else if (sPending != mPending && sPosted != mPending) {
                if (mPending.bar != null) {
                    mPending.bar.dismiss();
                    mPending.bar = null;
                    mPending.host = null;
                }
                deliver(mContext, mPending);
            }
        }
    }

    /**
     * Rewords a message still on screen (or still waiting for its screen) that reads {@code from} -
     * e.g. "Download started" once a small file is already done before the Snackbar has gone.
     * Does nothing once the message is gone or another one replaced it.
     */
    public static void replaceText(CharSequence from, CharSequence to) {
        Pending pending = sPending != null ? sPending : sPosted;
        if (pending != null && TextUtils.equals(pending.text, from)) {
            // In place: the scheduled deliveries and the fallback Toast know it by identity. A new
            // object here left all of them waiting for one that was gone - message lost.
            pending.text = to;
            return;
        }
        Snackbar last = sLast != null ? sLast.get() : null;
        if (last != null && last.isShownOrQueued() && TextUtils.equals(sLastText, from)) {
            last.setText(to);
            sLastText = to;
        }
    }

    private static boolean canHost(@Nullable Activity activity) {
        return activity != null && !activity.isFinishing() && !activity.isDestroyed()
                && !isOverlay(activity);
    }

    /** A screen that is only a sheet over the one behind it: its message goes to that one. */
    private static boolean isOverlay(@Nullable Activity activity) {
        return activity instanceof MobileAppDialogActivity || activity instanceof MobileUpdateActivity;
    }

    /** A non-blocking notice with the requested three-second default lifetime. */
    @Nullable
    public static Snackbar showTransient(Activity activity, CharSequence text, @Nullable CharSequence action,
                                         @Nullable Runnable onAction) {
        return showTransient(activity, text, action, onAction, null, 3_000);
    }

    @Nullable
    public static Snackbar showTransient(Activity activity, CharSequence text, @Nullable CharSequence action,
                                         @Nullable Runnable onAction, @Nullable Anchor anchor, int durationMs) {
        Activity front = sResumed != null ? sResumed.get() : null;
        if (front != activity || !canHost(front)) {
            return null;
        }
        return make(front, text, action, onAction, durationMs, anchor);
    }

    /** Show a short-lived notice owned by a control in the foreground content window. */
    @Nullable
    public static Snackbar showTransient(View button, CharSequence text, @Nullable CharSequence action,
                                         @Nullable Runnable onAction, int durationMs) {
        Context context = button.getContext();
        while (context instanceof ContextWrapper && !(context instanceof Activity)) {
            context = ((ContextWrapper) context).getBaseContext();
        }
        if (!(context instanceof Activity) || !button.isAttachedToWindow()) return null;
        Activity host = (Activity) context;
        return canHost(host) ? make(host, text, action, onAction, durationMs, anchor(button)) : null;
    }

    /** Start the result lifetime when the operation completes. */
    private static void finishTransient(@Nullable Snackbar notice, CharSequence text,
                                       @Nullable CharSequence action, @Nullable Runnable onAction) {
        if (notice == null || !notice.isShownOrQueued()) return;
        notice.setText(text);
        if (sLast != null && sLast.get() == notice) sLastText = text;
        notice.setAction(action, onAction == null ? null : v -> onAction.run());
        notice.setDuration(action == null ? 3_000 : ACTION_DURATION_MS);
        notice.show();
    }

    @Nullable
    private static Snackbar make(Activity activity, CharSequence text, @Nullable CharSequence action,
                             @Nullable Runnable onAction, int durationMs, @Nullable Anchor anchor) {
        return make(activity, text, action, onAction, durationMs, anchor, null);
    }

    @Nullable
    private static Snackbar make(Activity activity, CharSequence text, @Nullable CharSequence action,
                             @Nullable Runnable onAction, int durationMs, @Nullable Anchor anchor,
                             @Nullable Pending pending) {
        View root = activity.findViewById(android.R.id.content);
        if (root == null) {
            return null;
        }
        Snackbar snackbar = configureNotice(activity, root, text, action, onAction, durationMs, anchor, pending);
        sLast = new WeakReference<>(snackbar);
        sLastText = text;
        snackbar.show();
        return snackbar;
    }

    static Snackbar configureNotice(Activity activity, View root, CharSequence text, @Nullable CharSequence action,
                                    @Nullable Runnable onAction, int durationMs, @Nullable Anchor anchor) {
        return configureNotice(activity, root, text, action, onAction, durationMs, anchor, null);
    }

    private static Snackbar configureNotice(Activity activity, View root, CharSequence text,
                                    @Nullable CharSequence action, @Nullable Runnable onAction,
                                    int durationMs, @Nullable Anchor anchor, @Nullable Pending pending) {
        Snackbar snackbar = Snackbar.make(root, text,
                durationMs == Snackbar.LENGTH_INDEFINITE || durationMs > 0 ? durationMs : action != null ? ACTION_DURATION_MS : PLAIN_DURATION_MS);
        if (snackbar.getView().getBackground() != null) {
            snackbar.getView().getBackground().mutate().setTint(
                    activity.getColor(R.color.mobile_color_snackbar_surface));
        }
        if (action != null && onAction != null) {
            snackbar.setAction(action, v -> withAnchor(anchor, onAction));
        }
        View bar = snackbar.getView();
        TextView message = bar.findViewById(
                com.google.android.material.R.id.snackbar_text);
        message.setMaxLines(Integer.MAX_VALUE);
        message.setEllipsize(null);
        snackbar.setMaxInlineActionWidth(-1);
        snackbar.setGestureInsetBottomIgnored(true);
        ViewGroup parent = (ViewGroup) bar.getParent();
        // Before show the Snackbar is not attached; its layout params belong to the content host.
        if (parent == null) parent = (ViewGroup) root;
        final ViewGroup host = parent;
        Rect anchorBounds = new Rect();
        NoticeWidth sizing = new NoticeWidth(bar, message);
        AnchorPositioning positioning = anchor == null ? null : new AnchorPositioning();
        if (positioning != null) {
            positioning.awaitingStableLayout = true;
            bar.setAlpha(0f);
            if (pending != null) pending.positioning = positioning;
        }
        ViewTreeObserver.OnPreDrawListener trackAnchor = () -> {
            boolean changed = updateGeometry(bar, host, anchor, anchorBounds, sizing);
            if (positioning == null || !positioning.awaitingStableLayout) return true;
            // An anchored notice starts with the host's ordinary bottom margins. Keep its first
            // measured layout from being drawn there before the anchor-aware margins take effect.
            if (bar.getMeasuredHeight() > 0 && !changed) {
                bar.setAlpha(1f);
                positioning.awaitingStableLayout = false;
                return true;
            }
            return !changed;
        };
        ViewCompat.setOnApplyWindowInsetsListener(bar, (view, insets) -> {
            updateGeometry(bar, host, anchor, anchorBounds, sizing);
            return WindowInsetsCompat.CONSUMED;
        });
        View.OnLayoutChangeListener listener =
                (v, l, t, r, b, ol, ot, or, ob) -> updateGeometry(bar, host, anchor, anchorBounds, sizing);
        host.addOnLayoutChangeListener(listener);
        bar.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View view) {
                host.getViewTreeObserver().addOnPreDrawListener(trackAnchor);
                updateGeometry(bar, host, anchor, anchorBounds, sizing);
            }
            @Override public void onViewDetachedFromWindow(View view) {
                host.removeOnLayoutChangeListener(listener);
                host.getViewTreeObserver().removeOnPreDrawListener(trackAnchor);
            }
        });
        updateGeometry(bar, host, anchor, anchorBounds, sizing);
        return snackbar;
    }

    private static boolean updateGeometry(View bar, ViewGroup host, @Nullable Anchor anchor, Rect bounds, NoticeWidth sizing) {
        if (!(bar.getLayoutParams() instanceof ViewGroup.MarginLayoutParams)) return false;
        View window = host.getRootView();
        WindowInsetsCompat insets = ViewCompat.getRootWindowInsets(host);
        androidx.core.graphics.Insets safe = insets == null ? androidx.core.graphics.Insets.NONE
                : insets.getInsets(WindowInsetsCompat.Type.systemBars()
                        | WindowInsetsCompat.Type.displayCutout());
        int[] location = new int[2];
        host.getLocationInWindow(location);
        // A host can temporarily extend past the decor during a resize. Negative space
        // outside the window is not a system inset: never invent an inset from it.
        int left = Math.max(0, safe.left - Math.max(0, location[0] + host.getPaddingLeft()));
        int right = Math.max(0, safe.right - Math.max(0, window.getWidth() - location[0]
                - host.getWidth() + host.getPaddingRight()));
        int available = Math.max(0, host.getWidth() - host.getPaddingLeft()
                - host.getPaddingRight() - left - right);
        int width = sizing.fit(Math.round(available * 0.8f));
        ViewGroup.MarginLayoutParams margins = (ViewGroup.MarginLayoutParams) bar.getLayoutParams();
        int oldWidth = margins.width;
        int oldLeft = margins.leftMargin;
        int oldRight = margins.rightMargin;
        int oldBottom = margins.bottomMargin;
        margins.width = width;
        margins.leftMargin = left + (available - width) / 2;
        margins.rightMargin = right + (available - width + 1) / 2;
        // Only add the part of the safe inset not already reserved by the host.
        margins.bottomMargin = Math.round(12 * host.getResources().getDisplayMetrics().density)
                + Math.max(0, safe.bottom - Math.max(0, window.getHeight() - location[1]
                        - host.getHeight() + host.getPaddingBottom()));
        if (anchor != null && bar.getMeasuredHeight() > 0 && anchor.boundsIn(host, bounds)) {
            int gap = Math.round(4 * host.getResources().getDisplayMetrics().density);
            int height = bar.getMeasuredHeight();
            int bottom = host.getHeight() - host.getPaddingBottom();
            int safeBottom = Math.min(bottom, window.getHeight() - safe.bottom - location[1]);
            int safeTop = Math.max(host.getPaddingTop(), safe.top - location[1]);
            int below = bounds.bottom + gap;
            boolean fitsBelow = below + height <= safeBottom;
            boolean fitsAbove = bounds.top - gap - height >= safeTop;
            if (fitsBelow || fitsAbove) {
                margins.bottomMargin = fitsBelow ? bottom - below - height : bottom - bounds.top + gap;
                int centerOffset = bounds.centerX() - host.getPaddingLeft() - left;
                int freeSpace = available - width;
                int offset = Math.max(0, Math.min(freeSpace, centerOffset - width / 2));
                margins.leftMargin = left + offset;
                margins.rightMargin = right + freeSpace - offset;
            }
        }
        boolean changed = oldWidth != margins.width || oldLeft != margins.leftMargin
                || oldRight != margins.rightMargin || oldBottom != margins.bottomMargin;
        if (changed) {
            bar.setLayoutParams(margins);
        }
        return changed;
    }

    private static final class NoticeWidth implements TextWatcher {
        private final View mBar;
        private final TextView mMessage;
        private final TextView mAction;
        private CharSequence mSource;
        private String mActionLabel;
        private int mLimit = -1;
        private int mWidth;
        private float mMessageSize;
        private float mActionSize;
        private boolean mFormatting;

        NoticeWidth(View bar, TextView message) {
            mBar = bar;
            mMessage = message;
            mAction = bar.findViewById(com.google.android.material.R.id.snackbar_action);
            mAction.setSingleLine(false);
            mAction.setEllipsize(null);
            mSource = message.getText();
            message.addTextChangedListener(this);
        }

        int fit(int limit) {
            String action = mAction.getVisibility() == View.VISIBLE ? mAction.getText().toString() : null;
            if (mLimit == limit && TextUtils.equals(mActionLabel, action)
                    && mMessageSize == mMessage.getTextSize() && mActionSize == mAction.getTextSize()) {
                return mWidth;
            }
            mLimit = limit;
            mActionLabel = action;
            mMessageSize = mMessage.getTextSize();
            mActionSize = mAction.getTextSize();
            LinearLayout content = (LinearLayout) mMessage.getParent();
            int shell = mBar.getPaddingLeft() + mBar.getPaddingRight()
                    + content.getPaddingLeft() + content.getPaddingRight();
            int messageSpace = horizontalSpace(mMessage);
            int inlineAction = 0;
            if (action != null) {
                mAction.setMaxWidth(Math.max(1, limit - shell));
                mAction.measure(View.MeasureSpec.makeMeasureSpec(Math.max(0, limit - shell), View.MeasureSpec.AT_MOST),
                        View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
                inlineAction = mAction.getMeasuredWidth() + margins(mAction);
            }
            int textLimit = Math.max(1, limit - shell - messageSpace);
            int full = desiredWidth(mSource, 0, mSource.length());
            int width = full + messageSpace + inlineAction;
            CharSequence display = mSource;
            boolean multiline = full > textLimit || mSource.toString().contains("\n");
            boolean stack = action != null && (multiline || width > limit - shell);
            content.setOrientation(stack ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
            if (stack) {
                int single = mBar.getResources().getDimensionPixelSize(
                        com.google.android.material.R.dimen.design_snackbar_padding_vertical);
                int doubleLine = mBar.getResources().getDimensionPixelSize(
                        com.google.android.material.R.dimen.design_snackbar_padding_vertical_2lines);
                mMessage.setPaddingRelative(mMessage.getPaddingStart(), doubleLine,
                        mMessage.getPaddingEnd(), doubleLine - single);
            }
            if (multiline) {
                int splitStart = -1;
                int splitEnd = -1;
                int best = textLimit + 1;
                String source = mSource.toString();
                if (full > textLimit && !source.contains("\n")) {
                    for (int i = 1; i < source.length() - 1; i++) {
                        if (!Character.isWhitespace(source.charAt(i))
                                || Character.isWhitespace(source.charAt(i - 1))) continue;
                        int end = i + 1;
                        while (end < source.length() && Character.isWhitespace(source.charAt(end))) end++;
                        if (end == source.length()) break;
                        int widest = Math.max(desiredWidth(mSource, 0, i),
                                desiredWidth(mSource, end, source.length()));
                        if (widest < best) {
                            best = widest;
                            splitStart = i;
                            splitEnd = end;
                        }
                    }
                }
                if (splitStart >= 0) {
                    display = new SpannableStringBuilder(mSource).replace(splitStart, splitEnd, "\n");
                    width = Math.max(best + messageSpace, inlineAction);
                } else {
                    width = Math.max(Math.min(full, textLimit) + messageSpace, inlineAction);
                }
            } else if (stack) {
                width = Math.max(full + messageSpace, inlineAction);
            }
            mFormatting = true;
            if (!TextUtils.equals(mMessage.getText(), display)) mMessage.setText(display);
            mFormatting = false;
            mWidth = Math.min(limit, width + shell);
            return mWidth;
        }

        private int desiredWidth(CharSequence text, int start, int end) {
            return (int) Math.ceil(Layout.getDesiredWidth(text, start, end, mMessage.getPaint()));
        }

        private static int horizontalSpace(TextView view) {
            return view.getCompoundPaddingLeft() + view.getCompoundPaddingRight() + margins(view);
        }

        private static int margins(View view) {
            return view.getLayoutParams() instanceof ViewGroup.MarginLayoutParams lp
                    ? lp.leftMargin + lp.rightMargin : 0;
        }

        @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
        @Override public void afterTextChanged(Editable s) { }

        @Override
        public void onTextChanged(CharSequence s, int start, int before, int count) {
            if (!mFormatting) {
                mSource = s;
                mLimit = -1;
            }
        }
    }

    private static final class Pending {
        /** Reworded in place by {@link #replaceText}. */
        CharSequence text;
        @Nullable CharSequence action;
        @Nullable Runnable onAction;
        int durationMs;
        @Nullable Snackbar bar;
        @Nullable WeakReference<Activity> host;
        boolean dismissed;
        @Nullable final Anchor anchor;
        @Nullable AnchorPositioning positioning;
        long enqueuedAtMs;

        void awaitAnchorPosition() {
            if (positioning == null || bar == null) return;
            positioning.awaitingStableLayout = true;
            bar.getView().setAlpha(0f);
        }

        Pending(CharSequence text, @Nullable CharSequence action, @Nullable Runnable onAction, int durationMs, @Nullable Anchor anchor) {
            this.anchor = anchor;
            this.text = text;
            this.action = action;
            this.onAction = onAction;
            this.durationMs = durationMs;
        }
    }

    private static final class AnchorPositioning {
        boolean awaitingStableLayout;
    }
}
