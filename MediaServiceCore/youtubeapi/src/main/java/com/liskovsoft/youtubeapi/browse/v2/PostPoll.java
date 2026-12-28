package com.liskovsoft.youtubeapi.browse.v2;

import com.google.gson.JsonElement;
import java.util.ArrayList;
import java.util.List;
import static com.liskovsoft.youtubeapi.browse.v2.ChannelProfileParser.*;

/** Public feed snapshot. Conditional percentages describe a possible vote, not a result. */
public final class PostPoll {
    public final List<String> labels = new ArrayList<>();
    public final List<String> results = new ArrayList<>();
    public final List<Float> percentages = new ArrayList<>();
    public final String total;
    public int selected = -1;
    public int reported;

    public PostPoll(JsonElement poll) {
        total = value(poll, "totalVotes");
        JsonElement choices = at(poll, "choices");
        if (choices == null || !choices.isJsonArray()) return;
        String selectedIndex = value(poll, "selectedChoiceIndex");
        int position = 0;
        for (JsonElement choice : choices.getAsJsonArray()) {
            boolean indexed = Integer.toString(position++).equals(selectedIndex);
            String label = text(at(choice, "text"));
            if (label == null) continue;
            JsonElement checked = at(choice, "isSelected");
            if (indexed || checked != null && checked.isJsonPrimitive() && checked.getAsBoolean())
                selected = labels.size();
            labels.add(label);
            String percent = value(choice, "votePercentageText", "votePercentage", "percentageText", "percentage");
            if (percent != null && percent.matches("\\d+(?:[.,]\\d+)?")) percent += "%";
            percentages.add(percentage(percent));
            String count = value(choice, "voteCountText", "voteCount", "votesText", "votes");
            String result = percent == null ? count : count == null ? percent : percent + " · " + count;
            results.add(result);
            if (result != null) reported++;
        }
    }

    // A count or a bound such as "<1%" is not an exact share.
    private static final java.util.regex.Pattern SHARE =
            java.util.regex.Pattern.compile("([0-9]{1,3}(?:[.,][0-9]+)?)[\\s\\p{Zs}]*%");

    private static Float percentage(String text) {
        if (text == null) return null;
        java.util.regex.Matcher match = SHARE.matcher(text);
        if (!match.matches()) return null;
        float value = Float.parseFloat(match.group(1).replace(',', '.'));
        return value <= 100f ? value : null;
    }

    private static String value(JsonElement node, String... keys) {
        for (String key : keys) {
            JsonElement field = at(node, key);
            if (field == null) continue;
            if (field.isJsonPrimitive() && field.getAsJsonPrimitive().isNumber()) return field.getAsString();
            String label = text(field);
            if (label != null && !label.trim().isEmpty()) return label.trim();
        }
        return null;
    }
}
