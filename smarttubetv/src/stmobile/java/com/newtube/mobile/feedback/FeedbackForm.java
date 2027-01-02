package com.newtube.mobile.feedback;

import android.app.Activity;
import android.content.Context;
import android.content.ClipData;
import android.content.ClipboardManager;
import com.liskovsoft.smartyoutubetv2.common.misc.AppAction;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.LayoutInflater;
import android.widget.*;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.textfield.TextInputLayout;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.MaterialAutoCompleteTextView;
import com.liskovsoft.sharedutils.okhttp.OkHttpManager;
import com.liskovsoft.smartyoutubetv2.tv.R;
import com.newtube.mobile.ui.common.MobileSnackbar;
import io.reactivex.rxjava3.core.Observable;
import io.reactivex.rxjava3.schedulers.Schedulers;
import io.reactivex.rxjava3.android.schedulers.AndroidSchedulers;
import io.reactivex.rxjava3.disposables.Disposable;
import okhttp3.*;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import okio.BufferedSink;
import org.json.JSONObject;

/** Lifecycle-bound form; ordinary text inputs retain the keyboard's own dictation support. */
public final class FeedbackForm {
    private final Call.Factory callFactory;
    private final io.reactivex.rxjava3.core.Scheduler ioScheduler;

    public FeedbackForm() { this(null, Schedulers.io()); }

    FeedbackForm(Call.Factory callFactory, io.reactivex.rxjava3.core.Scheduler ioScheduler) {
        this.callFactory = callFactory;
        this.ioScheduler = ioScheduler;
    }

    private static final String ENDPOINT = "https://150.136.243.44/v1/feedback";
    private static final MediaType JSON = MediaType.parse("application/json; charset=utf-8");
    private static final int CHECK_RECEIPT = -1;
    private static final int PICK_IMAGES = 0x5341;
    private Consumer<Intent> pickerResult;
    private Disposable imageLoad;
    private BottomSheetDialog dialog;
    private Disposable request;
    private Submission submission;
    private boolean busy;
    private boolean completed;

    public void close() {
        if (submission != null) submission.cancel();
        if (request != null) request.dispose();
        if (dialog != null) dialog.dismiss();
    }

    public void onActivityResult(Activity activity, int code, int result, Intent data) {
        if (code != PICK_IMAGES) return;
        FeedbackDraft.Session session = FeedbackDraft.Session.forTask(activity.getTaskId());
        if (!session.pickingImages) return;
        session.pickingImages = false;
        if (result != Activity.RESULT_OK) return;
        if (dialog == null || !dialog.isShowing()) show(activity);
        if (pickerResult != null) pickerResult.accept(data);
    }

    public void show(Activity activity) {
        if (dialog != null) return;
        completed = false;
        // Retire disk-backed drafts without importing them into this app session.
        activity.getSharedPreferences("feedback_draft", Context.MODE_PRIVATE).edit().remove("draft").apply();
        FeedbackDraft.Session session = FeedbackDraft.Session.forTask(activity.getTaskId());
        FeedbackDraft draft = new FeedbackDraft(session);
        Context context = new androidx.appcompat.view.ContextThemeWrapper(activity, R.style.MobileAlertDialog);
        LinearLayout content = new LinearLayout(context);
        content.setOrientation(LinearLayout.VERTICAL);
        int inset = Math.round(24 * activity.getResources().getDisplayMetrics().density);
        content.setPadding(inset, 0, inset, 0);
        String app;
        try { app = activity.getPackageManager().getPackageInfo(activity.getPackageName(), 0).versionName; }
        catch (Exception e) { return; }
        final String appVersion = app;
        TextView note = new TextView(context);
        note.setText(R.string.feedback_note);
        content.addView(note);
        RadioGroup type = typeSelector(content, draft.kind);
        String[] categories = {"Other", "Home", "Subscriptions", "Watch later", "Playlist", "Channel", "Search", "Player", "Settings"};
        MaterialAutoCompleteTextView screen = dropdown(content, R.string.feedback_screen,
                R.array.feedback_screens, categories, draft.screen);
        EditText description = field(content, R.string.feedback_description, draft.description, true, 6000);
        description.setGravity(android.view.Gravity.TOP | android.view.Gravity.START);
        // Double the normal three-line field including its themed inner padding.
        int descriptionHeight = description.getLineHeight() * description.getMinLines()
                + description.getCompoundPaddingTop() + description.getCompoundPaddingBottom();
        description.setMinHeight(descriptionHeight * 2);
        Button addImages = new Button(context);
        addImages.setText(R.string.feedback_add_images);
        addFormRow(content, addImages);
        HorizontalScrollView previews = new HorizontalScrollView(context);
        LinearLayout thumbnails = new LinearLayout(context);
        previews.addView(thumbnails);
        content.addView(previews);
        TextView imageError = new TextView(context);
        imageError.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        imageError.setVisibility(View.GONE);
        content.addView(imageError);
        EditText steps = field(content, R.string.feedback_steps, draft.steps, true, 4000);
        EditText expected = field(content, R.string.feedback_expected, draft.expected, true, 4000);
        AppAction.FEEDBACK_OPEN.record();
        String snapshot = draft.actions.isEmpty() ? AppAction.snapshot() : draft.actions;
        LinearLayout actions = new LinearLayout(context);
        actions.setOrientation(LinearLayout.VERTICAL);
        addFormRow(content, actions);
        Button actionsPreview = new Button(context);
        actionsPreview.setText(R.string.feedback_actions_view);
        actions.addView(actionsPreview);
        TextView log = new TextView(context);
        log.setTypeface(android.graphics.Typeface.MONOSPACE);
        log.setTextSize(12);
        log.setText(snapshot);
        log.setVisibility(View.GONE);
        actions.addView(log);
        Button copy = new Button(context);
        copy.setText(R.string.feedback_actions_copy);
        copy.setVisibility(View.GONE);
        actions.addView(copy);
        actionsPreview.setOnClickListener(v -> {
            boolean expand = log.getVisibility() != View.VISIBLE;
            log.setVisibility(expand ? View.VISIBLE : View.GONE);
            copy.setVisibility(log.getVisibility());
            actionsPreview.setText(expand ? R.string.feedback_actions_hide : R.string.feedback_actions_view);
        });
        copy.setOnClickListener(v -> {
            ClipboardManager clipboard = context.getSystemService(ClipboardManager.class);
            if (clipboard == null) return;
            clipboard.setPrimaryClip(ClipData.newPlainText(context.getString(R.string.feedback_actions_view), snapshot));
            if (Build.VERSION.SDK_INT < 33) Toast.makeText(context, R.string.feedback_actions_copied, Toast.LENGTH_SHORT).show();
        });
        CheckBox attach = new CheckBox(context);
        attach.setText(R.string.feedback_actions_attach);
        attach.setChecked(!draft.actions.isEmpty());
        actions.addView(attach);
        TextView versions = new TextView(context);
        versions.setText(activity.getString(R.string.feedback_versions, app, Build.VERSION.RELEASE));
        versions.setTextAppearance(context, R.style.MobileAlertDialogBody);
        addFormRow(content, versions);
        View surface = LayoutInflater.from(context).inflate(R.layout.sheet_mobile_feedback, null);
        androidx.core.widget.NestedScrollView scroll = surface.findViewById(R.id.feedback_scroll);
        content.setPadding(inset, 0, inset, Math.round(16 * activity.getResources().getDisplayMetrics().density));
        scroll.addView(content);
        dialog = new BottomSheetDialog(activity);
        final BottomSheetDialog sheet = dialog;
        dialog.setContentView(surface);
        dialog.getBehavior().setMaxWidth(-1);
        dialog.getBehavior().setSkipCollapsed(true);
        dialog.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        dialog.show();
        dialog.getBehavior().setState(BottomSheetBehavior.STATE_EXPANDED);
        View decor = dialog.getWindow().getDecorView();
        Runnable fit = () -> {
            int height = decor.getHeight();
            if (height <= 0) height = activity.getWindow().getDecorView().getHeight();
            if (height <= 0) return;
            int cap = Math.round(height * 0.85f);
            if (sheet.getBehavior().getMaxHeight() != cap) {
                sheet.getBehavior().setMaxHeight(cap);
                surface.requestLayout();
            }
        };
        decor.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> fit.run());
        surface.post(fit);
        Button send = surface.findViewById(R.id.feedback_send);
        Button cancel = surface.findViewById(R.id.feedback_cancel);
        cancel.setBackground(null);
        cancel.setOnClickListener(v -> sheet.dismiss());
        send.setBackground(null);
        send.setTextColor(androidx.core.content.ContextCompat.getColorStateList(context, R.color.mobile_dialog_button_text));
        boolean[] loading = {false};
        Runnable update = () -> {
            draft.description = description.getText().toString();
            draft.steps = steps.getText().toString(); draft.expected = expected.getText().toString();
            ((View) steps.getParent().getParent()).setVisibility("bug".equals(draft.kind) ? View.VISIBLE : View.GONE);
            ((View) expected.getParent().getParent()).setVisibility("bug".equals(draft.kind) ? View.VISIBLE : View.GONE);
            boolean bug = "bug".equals(draft.kind);
            actions.setVisibility(bug ? View.VISIBLE : View.GONE);
            attach.setEnabled(!busy);
            draft.actions = bug && attach.isChecked() ? snapshot : "";
            if (!completed) draft.save();
            send.setEnabled(!busy && !loading[0] && draft.canSend());
        };
        TextWatcher watcher = new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            public void onTextChanged(CharSequence s, int start, int before, int count) { update.run(); }
            public void afterTextChanged(Editable s) { }
        };
        for (EditText edit : new EditText[]{description, steps, expected}) edit.addTextChangedListener(watcher);
        attach.setOnCheckedChangeListener((button, checked) -> update.run());
        type.setOnCheckedChangeListener((group, checkedId) -> {
            draft.kind = checkedId == R.id.feedback_type_error ? "bug"
                    : checkedId == R.id.feedback_type_improvement ? "enhancement" : "";
            if (!"bug".equals(draft.kind)) attach.setChecked(false);
            update.run();
        });
        screen.setOnItemClickListener((parent, view, position, id) -> {
            draft.screen = categories[position]; update.run();
        });
        Runnable renderImages = () -> {
            addImages.setEnabled(!busy && !loading[0]);
            thumbnails.removeAllViews();
            int side = Math.round(80 * context.getResources().getDisplayMetrics().density);
            int index = 0;
            for (FeedbackImage image : draft.images()) {
                index++;
                FrameLayout tile = new FrameLayout(context);
                ImageView preview = new ImageView(context);
                preview.setScaleType(ImageView.ScaleType.CENTER_CROP);
                preview.setImageBitmap(image.preview);
                preview.setContentDescription(context.getString(R.string.feedback_image_preview, index));
                tile.addView(preview, new FrameLayout.LayoutParams(side, side,
                        android.view.Gravity.TOP | android.view.Gravity.LEFT));
                ImageButton remove = new ImageButton(context);
                remove.setImageResource(R.drawable.ic_sheet_close);
                remove.setImageTintList(android.content.res.ColorStateList.valueOf(android.graphics.Color.WHITE));
                remove.setScaleType(ImageView.ScaleType.CENTER);
                float density = context.getResources().getDisplayMetrics().density;
                int radius = Math.round(24 * density);
                android.graphics.drawable.GradientDrawable circle = new android.graphics.drawable.GradientDrawable();
                circle.setShape(android.graphics.drawable.GradientDrawable.OVAL);
                circle.setColor(0xCC000000);
                remove.setBackground(new android.graphics.drawable.InsetDrawable(circle, Math.round(10 * density)));
                remove.setPadding(0, 0, 0, 0);
                remove.setContentDescription(context.getString(R.string.feedback_remove_image_number, index));
                remove.setEnabled(!busy && !loading[0]);
                remove.setOnClickListener(v -> {
                    draft.removeImage(image);
                    showImageError(imageError, 0);
                    thumbnails.removeView(tile);
                    refreshThumbnails(thumbnails, context);
                });
                FrameLayout.LayoutParams corner = new FrameLayout.LayoutParams(2 * radius, 2 * radius,
                        android.view.Gravity.TOP | android.view.Gravity.LEFT);
                corner.leftMargin = corner.topMargin = side - radius;
                tile.addView(remove, corner);
                thumbnails.addView(tile);
            }
        };
        renderImages.run();
        addImages.setOnClickListener(v -> {
            if (session.pickingImages) return;
            showImageError(imageError, 0);
            if (draft.images().size() >= FeedbackImage.MAX_COUNT) {
                showImageError(imageError, R.string.feedback_image_count);
                return;
            }
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                    .setType("image/*").putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"image/png", "image/jpeg"})
                    .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
            try {
                activity.startActivityForResult(intent, PICK_IMAGES);
                session.pickingImages = true;
            } catch (RuntimeException e) {
                showImageError(imageError, R.string.feedback_image_invalid);
            }
        });
        pickerResult = data -> {
            if (busy || loading[0]) return;
            List<Uri> selected = new ArrayList<>();
            int room = FeedbackImage.MAX_COUNT - draft.images().size();
            if (data != null && data.getClipData() != null) {
                android.content.ClipData clip = data.getClipData();
                if (clip.getItemCount() > room) {
                    showImageError(imageError, R.string.feedback_image_count);
                    return;
                }
                for (int i = 0; i < clip.getItemCount(); i++) selected.add(clip.getItemAt(i).getUri());
            } else if (data != null && data.getData() != null && room > 0) {
                selected.add(data.getData());
            }
            if (selected.isEmpty()) {
                showImageError(imageError, R.string.feedback_image_invalid);
                return;
            }
            loading[0] = true;
            showImageError(imageError, 0);
            renderImages.run();
            update.run();
            imageLoad = Observable.fromCallable(() -> loadImages(activity, selected))
                    .subscribeOn(ioScheduler).observeOn(AndroidSchedulers.mainThread())
                    .subscribe(result -> {
                        if (!sheet.isShowing()) return;
                        loading[0] = false;
                        draft.addImages(result.images);
                        showImageError(imageError, result.error);
                        renderImages.run();
                        update.run();
                    }, error -> {
                        if (!sheet.isShowing()) return;
                        loading[0] = false;
                        showImageError(imageError, R.string.feedback_image_invalid);
                        renderImages.run();
                        update.run();
                    });
        };
        update.run();
        dialog.setOnDismissListener(d -> {
            if (!completed) draft.save();
            pickerResult = null;
            if (imageLoad != null) imageLoad.dispose();
            if (submission != null) submission.cancel();
            if (request != null) request.dispose();
            imageLoad = null;
            submission = null;
            request = null;
            dialog = null;
            busy = false;
        });
        send.setOnClickListener(v -> {
            if (busy || loading[0] || session.pickingImages) return;
            final String payload;
            final String lookup;
            try {
                payload = draft.prepare(appVersion, Build.VERSION.RELEASE);
                lookup = new JSONObject().put("reportId", new JSONObject(payload).getString("reportId")).toString();
            }
            catch (Exception e) { MobileSnackbar.show(activity, R.string.feedback_invalid); return; }
            List<FeedbackImage> images = draft.images();
            showImageError(imageError, 0);
            busy = true;
            renderImages.run();
            for (EditText edit : new EditText[]{description, steps, expected}) edit.setEnabled(false);
            setTypeEnabled(type, false); setSelectorEnabled(screen, false); update.run();
            send.setText(R.string.feedback_sending);
            cancel.setEnabled(false);
            // Keep the active call cancellable from scheduling through the final lookup.
            Submission attempt = new Submission(createCall(ENDPOINT,
                    images.isEmpty() ? RequestBody.create(JSON, payload) : imageBody(payload, images),
                    images.isEmpty() ? 25 : 75));
            submission = attempt;
            request = Observable.fromCallable(() -> upload(attempt, payload, !images.isEmpty()))
                    .subscribeOn(ioScheduler)
                    .flatMap(result -> result == CHECK_RECEIPT ? checkReceipt(attempt, lookup)
                            : Observable.just(result))
                    .onErrorReturnItem(R.string.feedback_failed)
                    .doFinally(attempt::cancel)
                    .observeOn(AndroidSchedulers.mainThread()).subscribe(result -> {
                if (activity.isDestroyed() || activity.isFinishing() || !sheet.isShowing()) return;
                if (result == 0) {
                    completed = true; draft.clear(); sheet.dismiss();
                    MobileSnackbar.show(activity, R.string.feedback_success);
                } else {
                    send.setText(R.string.feedback_retry);
                    cancel.setEnabled(true);
                    restore(type, screen, description, steps, expected);
                    renderImages.run();
                    update.run();
                    if (!images.isEmpty() && (result == R.string.feedback_image_upload || result == R.string.feedback_image_invalid)) {
                        showImageError(imageError, result);
                    } else {
                        MobileSnackbar.show(activity, result);
                    }
                }
            });
        });
    }

    private static void refreshThumbnails(LinearLayout thumbnails, Context context) {
        for (int index = 0; index < thumbnails.getChildCount(); index++) {
            FrameLayout tile = (FrameLayout) thumbnails.getChildAt(index);
            tile.getChildAt(0).setContentDescription(context.getString(R.string.feedback_image_preview, index + 1));
            tile.getChildAt(1).setContentDescription(context.getString(R.string.feedback_remove_image_number, index + 1));
        }
    }

    private static void showImageError(TextView view, int message) {
        view.setVisibility(message == 0 ? View.GONE : View.VISIBLE);
        if (message != 0) view.setText(message);
    }

    private static final class ImageSelection {
        final List<FeedbackImage> images = new ArrayList<>();
        int error;
    }

    private static ImageSelection loadImages(Activity activity, List<Uri> selected) {
        ImageSelection result = new ImageSelection();
        for (Uri uri : selected) {
            if (Thread.currentThread().isInterrupted()) break;
            try {
                if (uri == null || !"content".equals(uri.getScheme())) throw new IOException();
                result.images.add(FeedbackImage.load(activity.getContentResolver(), uri));
            } catch (FeedbackImage.TooLarge e) {
                result.error = R.string.feedback_image_size;
            } catch (IOException | RuntimeException e) {
                result.error = R.string.feedback_image_invalid;
            }
        }
        return result;
    }

    private static RequestBody imageBody(String payload, List<FeedbackImage> images) {
        byte[] message = payload.getBytes(StandardCharsets.UTF_8);
        return new RequestBody() {
            @Override public MediaType contentType() { return MediaType.parse("application/vnd.salut.feedback"); }

            @Override public long contentLength() {
                long bytes = 4 + message.length;
                for (FeedbackImage image : images) bytes += 4 + image.data.length;
                return bytes;
            }

            @Override public void writeTo(BufferedSink sink) throws IOException {
                sink.writeInt(message.length).write(message);
                for (FeedbackImage image : images) sink.writeInt(image.data.length).write(image.data);
            }
        };
    }

    private int upload(Submission attempt, String payload, boolean hasImages) {
        try (Response response = attempt.active.execute()) {
            switch (response.code()) {
                case 202:
                    return FeedbackDraft.accepted(202, receipt(response), payload) ? 0 : CHECK_RECEIPT;
                case 400:
                    return hasImages ? R.string.feedback_image_invalid : R.string.feedback_invalid;
                case 409:
                    return R.string.feedback_invalid;
                case 413:
                    return hasImages ? R.string.feedback_image_upload : R.string.feedback_invalid;
                case 429:
                    return R.string.feedback_rate;
                default:
                    return CHECK_RECEIPT;
            }
        } catch (IOException e) {
            return CHECK_RECEIPT;
        }
    }

    private Observable<Integer> checkReceipt(Submission attempt, String lookup) {
        return Observable.range(0, 3)
                .concatMap(index -> Observable.timer(index == 0 ? 0 : 1, TimeUnit.SECONDS, ioScheduler)
                        .map(tick -> lookupReceipt(attempt, lookup)))
                .takeUntil(result -> result != R.string.feedback_failed)
                .last(R.string.feedback_failed).toObservable();
    }

    private int lookupReceipt(Submission attempt, String lookup) {
        Call check = createCall(ENDPOINT + "/status", RequestBody.create(JSON, lookup), 3);
        if (!attempt.use(check)) return R.string.feedback_failed;
        try (Response response = check.execute()) {
            if (response.code() == 200 && FeedbackDraft.matchesReceipt(receipt(response), lookup)) return 0;
            if (response.code() == 429) return R.string.feedback_rate;
        } catch (IOException ignored) {
            // The upload may still finish on the receiver. Try the next bounded lookup.
        }
        return R.string.feedback_failed;
    }

    private static String receipt(Response response) throws IOException {
        return response.body() == null ? "" : response.peekBody(1024).string();
    }

    private static final class Submission {
        private Call active;
        private boolean cancelled;

        Submission(Call upload) { active = upload; }

        synchronized boolean use(Call next) {
            if (cancelled) return false;
            active = next;
            return true;
        }

        synchronized void cancel() {
            cancelled = true;
            active.cancel();
        }
    }

    private Call createCall(String url, RequestBody body, int timeoutSeconds) {
        Request request = new Request.Builder().url(url).post(body).build();
        if (callFactory != null) return callFactory.newCall(request);
        // Share scheduling/pooling, but never inherit legacy TLS overrides or interceptors.
        OkHttpClient shared = OkHttpManager.instance().getClient();
        return new OkHttpClient.Builder().dispatcher(shared.dispatcher()).connectionPool(shared.connectionPool())
                .followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false)
                .callTimeout(timeoutSeconds, TimeUnit.SECONDS).build().newCall(request);
    }

    private void restore(RadioGroup type, MaterialAutoCompleteTextView screen, EditText... fields) {
        busy = false; setTypeEnabled(type, true); setSelectorEnabled(screen, true);
        for (EditText field : fields) field.setEnabled(true);
    }

    private static RadioGroup typeSelector(LinearLayout parent, String selected) {
        View container = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.mobile_feedback_type, parent, false);
        RadioGroup group = container.findViewById(R.id.feedback_type_group);
        String[] labels = parent.getResources().getStringArray(R.array.feedback_types);
        ((RadioButton) group.findViewById(R.id.feedback_type_error)).setText(labels[0]);
        ((RadioButton) group.findViewById(R.id.feedback_type_improvement)).setText(labels[1]);
        if ("bug".equals(selected)) group.check(R.id.feedback_type_error);
        else if ("enhancement".equals(selected)) group.check(R.id.feedback_type_improvement);
        addFormRow(parent, container);
        return group;
    }

    private static void setTypeEnabled(RadioGroup group, boolean enabled) {
        group.setEnabled(enabled);
        for (int i = 0; i < group.getChildCount(); i++) group.getChildAt(i).setEnabled(enabled);
    }

    private static void setSelectorEnabled(MaterialAutoCompleteTextView selector, boolean enabled) {
        android.view.ViewParent parent = selector.getParent();
        while (parent instanceof View && !(parent instanceof TextInputLayout)) parent = parent.getParent();
        if (parent instanceof TextInputLayout) ((TextInputLayout) parent).setEnabled(enabled);
        selector.setEnabled(enabled);
    }

    private static MaterialAutoCompleteTextView dropdown(LinearLayout parent, int label, int items,
                                                         String[] values, String selected) {
        TextInputLayout layout = (TextInputLayout) LayoutInflater.from(parent.getContext())
                .inflate(R.layout.mobile_feedback_dropdown, parent, false);
        layout.setHint(parent.getContext().getString(label));
        layout.setExpandedHintEnabled(false);
        MaterialAutoCompleteTextView selector = (MaterialAutoCompleteTextView) layout.getEditText();
        String[] labels = parent.getResources().getStringArray(items);
        selector.setAdapter(new ArrayAdapter<>(selector.getContext(),
                com.google.android.material.R.layout.mtrl_auto_complete_simple_item, labels));
        for (int i = 0; i < values.length; i++) {
            if (values[i].equals(selected)) selector.setText(labels[i], false);
        }
        addFormRow(parent, layout);
        return selector;
    }

    private static void addFormRow(LinearLayout parent, View row) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        params.topMargin = Math.round(12 * parent.getResources().getDisplayMetrics().density);
        parent.addView(row, params);
    }

    private static EditText field(LinearLayout parent, int label, String value, boolean multiline, int counterMaxLength) {
        TextInputLayout layout = new TextInputLayout(parent.getContext(), null,
                com.google.android.material.R.attr.textInputOutlinedStyle);
        layout.setHint(parent.getContext().getString(label));
        layout.setExpandedHintEnabled(false);
        layout.setCounterEnabled(true);
        layout.setCounterMaxLength(counterMaxLength);
        TextInputEditText edit = new TextInputEditText(layout.getContext());
        edit.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                | (multiline ? android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE : 0));
        edit.setMinLines(multiline ? 3 : 1); edit.setText(value);
        layout.addView(edit); addFormRow(parent, layout); return edit;
    }
}
