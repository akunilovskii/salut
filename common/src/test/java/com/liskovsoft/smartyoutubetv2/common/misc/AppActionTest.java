package com.liskovsoft.smartyoutubetv2.common.misc;

import org.junit.Test;
import static org.junit.Assert.*;

public class AppActionTest {
    @Test public void keepsOnlyFortyMostRecentDistinctEvents() {
        AppAction.History history = new AppAction.History();
        assertEquals("", history.snapshot());
        for (AppAction action : AppAction.values()) history.add(action);
        String[] lines = history.snapshot().split("\n");
        assertEquals(40, lines.length);
        assertTrue(lines[0].endsWith(" " + AppAction.values()[AppAction.values().length - 40]));
        for (String line : lines) assertTrue(line.matches("\\+\\d+ms [A-Z_]+"));
    }

    @Test public void repeatedEventMovesToEndWithoutChangingEarlierSnapshot() {
        AppAction.History history = new AppAction.History();
        history.add(AppAction.SWITCH_TAP);
        history.add(AppAction.ACCOUNT_MISSING);
        String before = history.snapshot();
        history.add(AppAction.SWITCH_TAP);
        assertTrue(before.endsWith("ACCOUNT_MISSING"));
        String[] lines = history.snapshot().split("\n");
        assertEquals(2, lines.length);
        assertTrue(lines[0].endsWith("ACCOUNT_MISSING"));
        assertTrue(lines[1].endsWith("SWITCH_TAP x2"));
    }
}
