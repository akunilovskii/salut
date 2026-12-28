package com.liskovsoft.youtubeapi.browse.v2;

import com.google.gson.JsonElement;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import static com.liskovsoft.youtubeapi.browse.v2.ChannelProfileParser.*;

/** Channel-only WEB shelves. Never use the selected Videos fallback as a Shorts or Live page. */
public final class ChannelClips {
    public final List<Clip> clips = new ArrayList<>();
    public final String[] sorts = new String[3];
    public String next, author, channel;

    public static final class Clip {
        public String id, title, thumbnail, views, date, duration;
        public boolean live, upcoming;
        public long scheduled;
    }

    static String token(JsonElement e) {
        return string(at(find(e, "continuationCommand"), "token"));
    }

    static JsonElement tab(JsonElement root, String suffix) {
        JsonElement tabs = find(at(root, "contents"), "tabs");
        if (tabs != null && tabs.isJsonArray()) for (JsonElement item : tabs.getAsJsonArray()) {
            JsonElement tab = at(item, "tabRenderer");
            String url = string(at(tab, "endpoint", "commandMetadata", "webCommandMetadata", "url"));
            if (url != null && url.matches(".*/" + suffix + "/?([?#].*)?")) return tab;
        }
        return null;
    }

    public static ChannelClips parse(JsonElement root, boolean shorts, boolean continuation, boolean hideUpcoming) {
        ChannelClips page = new ChannelClips();
        page.author = text(at(root, "metadata", "channelMetadataRenderer", "title"));
        if (page.author == null) page.author = text(find(at(root, "header"), "pageTitle"));
        JsonElement content = continuation ? find(root, "continuationItems")
                : at(tab(root, shorts ? "shorts" : "streams"), "content");
        if (continuation) {
            // Sort responses may put the new chip header before the grid.
            JsonElement actions = at(root, "onResponseReceivedActions");
            if (actions == null) actions = at(root, "onResponseReceivedEndpoints");
            if (actions != null) content = actions;
        }
        if (content == null) return page;
        JsonElement chips = at(find(content, "feedFilterChipBarRenderer"), "contents");
        if (chips == null) chips = find(content, "chips");
        JsonElement dropdown = find(find(chips, "showSheetCommand"), "listItems");
        if (dropdown != null) chips = dropdown;
        if (chips != null && chips.isJsonArray()) {
            int index = 0;
            for (JsonElement chip : chips.getAsJsonArray()) {
                if (index == 3) break;
                JsonElement renderer = at(chip, "chipCloudChipRenderer");
                if (renderer == null) renderer = at(chip, "chipViewModel");
                if (renderer == null) renderer = at(chip, "listItemViewModel");
                if (renderer == null) continue;
                String name = text(at(renderer, "text"));
                if (name == null) name = text(at(renderer, "title"));
                int slot = index++;
                if (name != null) {
                    String label = name.toLowerCase(java.util.Locale.ROOT);
                    if (label.startsWith("latest") || label.startsWith("нов")) slot = 0;
                    if (label.startsWith("popular") || label.startsWith("популяр")) slot = 1;
                    if (label.startsWith("oldest") || label.startsWith("стар")) slot = 2;
                }
                page.sorts[slot] = token(renderer);
            }
        }
        page.collect(content, hideUpcoming);
        return page;
    }

    private void collect(JsonElement node, boolean hideUpcoming) {
        if (node.isJsonArray()) {
            for (JsonElement child : node.getAsJsonArray()) collect(child, hideUpcoming);
        } else if (node.isJsonObject()) {
            for (Map.Entry<String, JsonElement> entry : node.getAsJsonObject().entrySet()) {
                JsonElement value = entry.getValue();
                switch (entry.getKey()) {
                    case "continuationItemRenderer": next = token(value); break;
                    case "shortsLockupViewModel":
                    case "reelItemRenderer":
                    case "videoRenderer":
                    case "gridVideoRenderer":
                    case "lockupViewModel":
                        Clip clip = clip(value);
                        if (clip.id != null && !(hideUpcoming && clip.upcoming)) clips.add(clip);
                        break;
                    case "header": case "menu": case "chips": case "chipCloudRenderer": break;
                    default: collect(value, hideUpcoming);
                }
            }
        }
    }

    private static final java.util.regex.Pattern VIEWS = java.util.regex.Pattern.compile(
            "(?iu)(?:[0-9][0-9.,\\p{Zs}]*|нет|no)\\s*(?:(?:тыс(?:яч[аи]?)?|млн|миллион(?:а|ов)?|млрд|[kmb])\\.?)?[\\s\\p{Zs}]*(?:просмотр(?:ов|а)?|просм\\.?|views?)(?![\\p{L}\\d])");

    private static String viewLabel(JsonElement node) {
        if (node == null) return null;
        if (node.isJsonPrimitive()) {
            java.util.regex.Matcher match = VIEWS.matcher(node.getAsString());
            if (match.find()) return match.group();
        } else if (node.isJsonObject()) {
            for (Map.Entry<String, JsonElement> field : node.getAsJsonObject().entrySet()) {
                String label = viewLabel(field.getValue());
                if (label != null) return label;
            }
        } else if (node.isJsonArray()) for (JsonElement child : node.getAsJsonArray()) {
            String label = viewLabel(child);
            if (label != null) return label;
        }
        return null;
    }

    private static Clip clip(JsonElement node) {
        Clip c = new Clip();
        c.id = string(at(node, "videoId"));
        if (c.id == null) c.id = string(at(find(node, "reelWatchEndpoint"), "videoId"));
        if (c.id == null) c.id = string(at(node, "contentId"));
        if (c.id == null) c.id = string(at(find(node, "watchEndpoint"), "videoId"));
        JsonElement overlay = at(node, "overlayMetadata");
        c.title = text(at(overlay, "primaryText"));
        if (c.title == null) c.title = text(at(node, "headline"));
        if (c.title == null) c.title = text(find(node, "title"));
        c.thumbnail = image(at(node, "thumbnail"));
        if (c.thumbnail == null) c.thumbnail = image(at(node, "contentImage"));
        if (c.thumbnail == null) c.thumbnail = image(find(at(node, "onTap"), "reelWatchEndpoint"));
        c.views = text(at(overlay, "secondaryText"));
        if (c.views == null) c.views = text(at(node, "viewCountText"));
        if (c.views == null) c.views = text(at(node, "shortViewCountText"));
        if (c.views == null) c.views = viewLabel(at(node, "accessibilityText"));
        if (c.views == null) c.views = viewLabel(at(node, "accessibility"));
        if (c.views == null) c.views = viewLabel(at(node, "accessibilityData"));
        if (c.views == null) c.views = viewLabel(at(node, "thumbnailOverlays"));
        if (c.views == null) c.views = viewLabel(overlay);
        if (c.views == null) c.views = viewLabel(at(node, "metadata"));
        c.date = text(at(node, "publishedTimeText"));
        JsonElement parts = find(at(node, "metadata"), "metadataParts");
        if (parts != null && parts.isJsonArray()) for (JsonElement part : parts.getAsJsonArray()) {
            String label = text(at(part, "text"));
            if (c.views == null) c.views = label;
            else if (label != null && !label.equals(c.views)) c.date = label;
        }
        c.duration = text(at(node, "lengthText"));
        JsonElement badge = find(node, "thumbnailOverlayTimeStatusRenderer");
        if (c.duration == null) c.duration = text(at(badge, "text"));
        if (c.duration == null) c.duration = text(at(find(node, "thumbnailBadgeViewModel"), "text"));
        String style = string(at(badge, "style"));
        String type = string(find(node, "badgeStyle"));
        JsonElement time = at(node, "upcomingEventData", "startTime");
        if (time != null && time.isJsonPrimitive()) {
            try { c.scheduled = Long.parseLong(time.getAsString()) * 1000L; }
            catch (NumberFormatException ignored) { }
        }
        String schedule = (String.valueOf(c.duration) + " " + c.date + " " + c.views + " " +
                text(at(node, "accessibilityText"))).toLowerCase(java.util.Locale.ROOT);
        boolean planned = schedule.contains("запланирован") || schedule.contains("scheduled for")
                || schedule.contains("начнется через") || schedule.contains("начнётся через")
                || schedule.contains("premieres in") || schedule.contains("премьера через")
                || "скоро".equalsIgnoreCase(c.duration) || "upcoming".equalsIgnoreCase(c.duration);
        c.upcoming = planned || find(node, "upcomingEventBadge") != null || time != null || "UPCOMING".equals(style) || (type != null && type.contains("UPCOMING"));
        c.live = !c.upcoming && (find(node, "liveBadge") != null || "LIVE".equals(style) || (type != null && type.contains("LIVE")));
        return c;
    }
}
