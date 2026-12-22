package com.liskovsoft.smartyoutubetv2.common.misc;

import java.util.LinkedHashMap;
import java.util.Map;

/** Only fixed event names can enter feedback. Never accept log messages or user data. */
public enum AppAction {
    APP_START, BROWSE, CHANNEL, CHANNEL_UPLOADS, SETTINGS, SIGN_IN, SEARCH, SEARCH_SUBMIT,
    PLAYER, PLAY_REQUEST, PAUSE_REQUEST, FIRST_FRAME, PLAYER_ERROR, RECOVERY_EXHAUSTED,
    SWITCH_TAP, SWITCH_BUSY, SWITCH_SIGN_IN, SWITCH_SELECT, SWITCH_UNCHANGED,
    ACCOUNT_SELECTED, ACCOUNT_MISSING, ACCOUNT_CACHE_CLEARED, ACCOUNT_LOADS_CANCELLED,
    HOME, SUBSCRIPTIONS, HISTORY, PLAYLISTS, OTHER_SECTION, PULL_REFRESH, VIDEO_TAP,
    FEED_EMPTY, FEED_READY, FEED_ERROR, SIGN_IN_REQUIRED,
    WATCH_LATER, WL_CATALOG_REQUEST, WL_CARD_FOUND, WL_CARD_MISSING, WL_CATALOG_ERROR,
    WL_VIDEOS_REQUEST, WL_EMPTY, WL_READY, WL_ERROR, WL_CANCELLED,
    WL_ADD, WL_UNDO, WL_REORDER, WL_REMOVE, FEEDBACK_OPEN;

    private static final History history = new History();

    public void record() {
        history.add(this);
    }

    public static String snapshot() {
        return history.snapshot();
    }

    // Keep the last occurrence and count so frequent events cannot crowd out the cause.
    static final class History {
        private final long start = System.nanoTime();
        private final Map<AppAction, Entry> entries = new LinkedHashMap<>();

        synchronized void add(AppAction action) {
            Entry entry = entries.remove(action);
            if (entry == null) entry = new Entry();
            entry.count++;
            entry.millis = (System.nanoTime() - start) / 1_000_000L;
            entries.put(action, entry);
            if (entries.size() > 40) entries.remove(entries.keySet().iterator().next());
        }

        synchronized String snapshot() {
            StringBuilder result = new StringBuilder();
            for (Map.Entry<AppAction, Entry> item : entries.entrySet()) {
                Entry entry = item.getValue();
                if (result.length() > 0) result.append('\n');
                result.append('+').append(entry.millis).append("ms ").append(item.getKey().name());
                if (entry.count > 1) result.append(" x").append(entry.count);
            }
            return result.toString();
        }

        private static final class Entry {
            long millis;
            int count;
        }
    }
}
