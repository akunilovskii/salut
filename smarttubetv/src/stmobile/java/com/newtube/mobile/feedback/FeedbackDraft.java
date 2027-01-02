package com.newtube.mobile.feedback;

import org.json.JSONObject;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Private message draft and immutable retry envelope. No account or device identifiers. */
public final class FeedbackDraft {
    static final int MAX_TEXT_BYTES = 32768;

    public String kind = "", screen = "Other", description = "", steps = "", expected = "";
    String actions = "";
    private String reportId = "", attemptedPayload = "";
    private final Session session;
    private String savedFields;
    private final List<FeedbackImage> images;

    /** Process memory only; a different Android task starts with an empty draft. */
    static final class Session {
        private static int activeTaskId = Integer.MIN_VALUE;
        private static Session active;
        boolean pickingImages;
        private String contents = "{}";
        private final List<FeedbackImage> images = new ArrayList<>();

        static synchronized Session forTask(int taskId) {
            if (active == null || activeTaskId != taskId) {
                activeTaskId = taskId;
                active = new Session();
            }
            return active;
        }

        void clear() { contents = "{}"; images.clear(); }
    }

    FeedbackDraft(Session session) {
        this.session = session;
        this.images = session.images;
        try {
            JSONObject j = new JSONObject(session.contents);
            kind = j.optString("kind");
            String savedScreen = j.optString("screen");
            if (!savedScreen.isEmpty()) screen = savedScreen;
            description = j.optString("description");
            steps = j.optString("steps"); expected = j.optString("expected");
            if ("bug".equals(kind)) actions = j.optString("actions");
            reportId = j.optString("reportId"); attemptedPayload = j.optString("attemptedPayload");
        } catch (Exception ignored) { }
        try { savedFields = fields(true).toString(); } catch (Exception ignored) { }
    }

    List<FeedbackImage> images() { return new ArrayList<>(images); }

    void addImages(List<FeedbackImage> chosen) {
        if (chosen.isEmpty()) return;
        images.addAll(chosen);
        invalidateRetry();
    }

    void removeImage(FeedbackImage image) {
        if (images.remove(image)) invalidateRetry();
    }

    private void invalidateRetry() {
        reportId = "";
        attemptedPayload = "";
        save();
    }

    public void save() {
        try {
            JSONObject j = fields(true);
            String current = j.toString();
            if (!current.equals(savedFields)) { reportId = ""; attemptedPayload = ""; }
            savedFields = current;
            j.put("reportId", reportId).put("attemptedPayload", attemptedPayload);
            session.contents = j.toString();
        } catch (Exception e) { throw new IllegalStateException(e); }
    }

    private JSONObject fields(boolean draft) throws Exception {
        JSONObject j = new JSONObject().put("kind", kind).put("screen", screen)
                .put("description", description);
        if (draft || "bug".equals(kind)) {
            if (draft || !steps.isEmpty()) j.put("steps", steps);
            if (draft || !expected.isEmpty()) j.put("expected", expected);
            if (!actions.isEmpty()) j.put("actions", actions);
        }
        return j;
    }

    public boolean canSend() { return ("bug".equals(kind) || "enhancement".equals(kind)) && !description.trim().isEmpty(); }

    public String prepare(String app, String android) throws Exception {
        save();
        // An unchanged draft retries the original envelope, including its version metadata.
        if (!attemptedPayload.isEmpty() && !reportId.isEmpty()) {
            return attemptedPayload;
        }
        if (!canSend()) throw new IllegalArgumentException("required");
        if (screen.length() > 80 || description.length() > 6000
                || ("bug".equals(kind) && (steps.length() > 4000 || actions.length() > 4000 || expected.length() > 4000))
                || app.length() > 64 || android.length() > 32) throw new IllegalArgumentException("length");
        String content = fields(false).put("schemaVersion", 1).put("appVersion", app)
                .put("androidVersion", android).toString();
        reportId = UUID.randomUUID().toString();
        JSONObject body = new JSONObject(content).put("reportId", reportId);
        String raw = body.toString();
        if (raw.getBytes(StandardCharsets.UTF_8).length > MAX_TEXT_BYTES) throw new IllegalArgumentException("bytes");
        attemptedPayload = raw;
        save();
        return raw;
    }

    public static boolean accepted(int code, String receipt, String payload) {
        return code == 202 && matchesReceipt(receipt, payload);
    }

    static boolean matchesReceipt(String receipt, String payload) {
        try {
            JSONObject j = new JSONObject(receipt);
            return "accepted".equals(j.optString("status"))
                    && new JSONObject(payload).getString("reportId").equals(j.getString("reportId"));
        } catch (Exception e) { return false; }
    }

    public void clear() { session.clear(); }
}
