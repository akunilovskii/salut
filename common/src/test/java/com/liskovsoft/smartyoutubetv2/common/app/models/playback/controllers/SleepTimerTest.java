package com.liskovsoft.smartyoutubetv2.common.app.models.playback.controllers;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class SleepTimerTest {
    private static final long MINUTE = 60_000;
    private static final long TWO_HOURS = 120 * MINUTE;

    private final SleepTimer mTimer = new SleepTimer();

    @Test
    public void idleTimerPausesOnceAndResumingGivesAnotherFullInterval() {
        long startedAt = MINUTE;
        mTimer.restart(startedAt);
        assertFalse(mTimer.expireIfDue(startedAt + TWO_HOURS - 1, 2));
        assertTrue(mTimer.expireIfDue(startedAt + TWO_HOURS, 2));
        assertFalse(mTimer.expireIfDue(startedAt + TWO_HOURS + MINUTE, 2));

        long resumedAt = startedAt + TWO_HOURS + 20_000;
        assertTrue(mTimer.restart(resumedAt));
        assertFalse(mTimer.expireIfDue(resumedAt + 40_000, 2));
        assertFalse(mTimer.expireIfDue(resumedAt + TWO_HOURS - 1, 2));
        assertTrue(mTimer.expireIfDue(resumedAt + TWO_HOURS, 2));
    }

    @Test
    public void usingControlsBeforeExpiryRestartsTheSelectedFractionalInterval() {
        mTimer.restart(MINUTE);
        long interactedAt = 20 * MINUTE;
        assertFalse(mTimer.restart(interactedAt));

        assertFalse(mTimer.expireIfDue(31 * MINUTE, 0.5f));
        assertTrue(mTimer.expireIfDue(interactedAt + 30 * MINUTE, 0.5f));
    }

    @Test
    public void usingControlsWhileDisabledDoesNotEnableTimer() {
        mTimer.restart(MINUTE);
        assertFalse(mTimer.expireIfDue(MINUTE + TWO_HOURS, 0));
    }
}
