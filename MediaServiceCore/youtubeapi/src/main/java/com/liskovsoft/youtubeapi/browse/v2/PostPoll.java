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
            commands.add(at(choice, "selectServiceEndpoint"));
            results.add(text(at(choice, picked ? "votePercentageIfSelected" : "votePercentageIfNotSelected")));
        }
    }

    public boolean canVote(int index) { return path(index) != null && payload(index) != null; }

    String path(int index) {
        JsonElement command = commands.get(index);
        String path = string(at(command, "commandMetadata", "webCommandMetadata", "apiUrl"));
        if (path == null || !path.matches("/youtubei/v1/(backstage/(perform_post_action|perform_poll_action|vote)|comment/perform_comment_action|vote/submit_vote)"))
            return null;
        return path;
    }

    JsonObject payload(int index) {
        JsonElement command = commands.get(index);
        if (command == null || !command.isJsonObject()) return null;
        for (Map.Entry<String, JsonElement> field : command.getAsJsonObject().entrySet()) {
            if (!field.getKey().endsWith("Endpoint") || !field.getValue().isJsonObject()) continue;
            JsonObject data = field.getValue().getAsJsonObject().deepCopy();
            if ("performCommentActionEndpoint".equals(field.getKey()) && data.has("action")) {
                com.google.gson.JsonArray actions = new com.google.gson.JsonArray();
                actions.add(data.remove("action"));
                data.add("actions", actions);
            }
            if (data.size() != 0) return data;
        }
        return null;
    }
}
