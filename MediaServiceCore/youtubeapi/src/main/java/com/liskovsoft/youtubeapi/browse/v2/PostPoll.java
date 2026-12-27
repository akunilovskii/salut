package com.liskovsoft.youtubeapi.browse.v2;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.*;
import static com.liskovsoft.youtubeapi.browse.v2.ChannelProfileParser.*;

public final class PostPoll {
    public final List<String> labels = new ArrayList<>();
    public final List<String> results = new ArrayList<>();
    final List<JsonElement> commands = new ArrayList<>();
    public final String total;
    public int selected = -1;

    public PostPoll(JsonElement poll) {
        total = text(at(poll, "totalVotes"));
        JsonElement choices = at(poll, "choices");
        if (choices == null || !choices.isJsonArray()) return;
        JsonElement selectedIndex = at(poll, "selectedChoiceIndex");
        int position = -1;
        for (JsonElement choice : choices.getAsJsonArray()) {
            position++;
            String label = text(at(choice, "text"));
            if (label == null) continue;
            JsonElement checked = at(choice, "isSelected");
            boolean picked = checked != null && checked.isJsonPrimitive() && checked.getAsBoolean()
                    || selectedIndex != null && selectedIndex.isJsonPrimitive()
                    && Integer.toString(position).equals(selectedIndex.getAsString());
            if (picked) selected = labels.size();
            labels.add(label);
            commands.add(find(choice, "selectServiceEndpoint"));
            results.add(text(at(choice, picked ? "votePercentageIfSelected" : "votePercentageIfNotSelected")));
        }
    }

    public String authMode = "public";
    private static final String FEEDBACK = "/youtubei/v1/feedback";

    private static JsonElement service(JsonElement node) {
        if (node == null || !node.isJsonObject()) return null;
        for (String key : new String[]{"feedbackEndpoint", "performCommentActionEndpoint",
                "performPostActionEndpoint", "performBackstagePostActionEndpoint",
                "performPollActionEndpoint", "voteEndpoint", "submitVoteEndpoint"}) {
            if (at(node, key) != null) return node;
        }
        JsonElement nested = service(at(node, "innertubeCommand"));
        if (nested != null) return nested;
        JsonElement batch = at(node, "commandExecutorCommand", "commands");
        if (batch != null && batch.isJsonArray()) for (JsonElement command : batch.getAsJsonArray()) {
            nested = service(command);
            if (nested != null) return nested;
        }
        return null;
    }

    public String endpointClass(int index) {
        JsonElement command = service(commands.get(index));
        if (command == null) return commands.get(index) == null ? "absent" : "unsupported";
        if (at(command, "feedbackEndpoint") != null) return "feedback";
        if (at(command, "performCommentActionEndpoint") != null) return "commentAction";
        return "postAction";
    }

    public boolean canVote(int index) { return path(index) != null && payload(index) != null; }

    String path(int index) {
        JsonElement command = service(commands.get(index));
        if (command == null) return null;
        String path = string(at(command, "commandMetadata", "webCommandMetadata", "apiUrl"));
        if (path == null) path = string(at(commands.get(index), "commandMetadata", "webCommandMetadata", "apiUrl"));
        if (at(command, "feedbackEndpoint") != null) {
            return path == null || FEEDBACK.equals(path) ? FEEDBACK : null;
        }
        if (at(command, "performCommentActionEndpoint") != null) {
            String action = "/youtubei/v1/comment/perform_comment_action";
            return path == null || action.equals(path) ? action : null;
        }
        return path != null && path.matches("/youtubei/v1/(backstage/(perform_post_action|perform_poll_action|vote)|vote/submit_vote)")
                ? path : null;
    }

    JsonObject payload(int index) {
        JsonElement command = service(commands.get(index));
        if (command == null) return null;
        boolean feedback = at(command, "feedbackEndpoint") != null;
        if (feedback || at(command, "performCommentActionEndpoint") != null) {
            String value = feedback ? string(at(command, "feedbackEndpoint", "feedbackToken"))
                    : string(at(command, "performCommentActionEndpoint", "action"));
            if (value == null || value.trim().isEmpty()) return null;
            com.google.gson.JsonArray values = new com.google.gson.JsonArray();
            values.add(value);
            JsonObject data = new JsonObject();
            data.add(feedback ? "feedbackTokens" : "actions", values);
            return data;
        }
        for (String key : new String[]{"performPostActionEndpoint", "performBackstagePostActionEndpoint",
                "performPollActionEndpoint", "voteEndpoint", "submitVoteEndpoint"}) {
            JsonElement body = at(command, key);
            if (body != null && body.isJsonObject() && body.getAsJsonObject().size() > 0)
                return body.getAsJsonObject().deepCopy();
        }
        return null;
    }

    static boolean rejected(JsonObject answer) {
        if (at(answer, "error") != null) return true;
        String status = string(at(find(answer, "actionResult"), "status"));
        if (status != null && !"STATUS_SUCCEEDED".equals(status)) return true;
        JsonElement feedback = at(answer, "feedbackResponses");
        if (feedback != null && feedback.isJsonArray()) for (JsonElement response : feedback.getAsJsonArray()) {
            JsonElement processed = at(response, "isProcessed");
            if (processed != null && !processed.getAsBoolean()) return true;
        }
        return false;
    }

    boolean confirms(PostPoll original, int index) {
        return selected == index && labels.equals(original.labels);
    }
}
