package com.carrot28.callearth;

import org.junit.Test;

import static com.carrot28.callearth.AdFrequency.MINUTE;
import static org.junit.Assert.*;

public class AdFrequencyTest {
    private final long start = 100 * MINUTE;
    private final AdFrequency policy = new AdFrequency(start);

    @Test public void requiresSixCompletedViewsAndResetsAfterAd() {
        long now = start + 2 * MINUTE;
        for (int cycle = 0; cycle < 2; cycle++) {
            for (int i = 0; i < 5; i++) assertFalse(policy.returnedFromDetail(now, 0, 0));
            assertTrue(policy.returnedFromDetail(now, 0, 0));
            policy.adShown();
        }
    }

    @Test public void respectsStartupAndCooldownDuringFastNavigation() {
        for (int i = 0; i < 8; i++) assertFalse(policy.returnedFromDetail(start + MINUTE, 0, 0));
        long shown = start + 2 * MINUTE;
        assertTrue(policy.returnedFromDetail(shown, 0, 0));
        policy.adShown();
        for (int i = 0; i < 8; i++) assertFalse(policy.returnedFromDetail(shown + 5 * MINUTE - 1, shown, 0));
        assertTrue(policy.returnedFromDetail(shown + 5 * MINUTE, shown, 0));
    }

    @Test public void rewardSurvivesNewSessionAndQuietViewsDoNotCount() {
        long until = policy.earnedUntil(start);
        assertEquals(start + 30 * MINUTE, until);
        AdFrequency reopened = new AdFrequency(start + MINUTE);
        for (int i = 0; i < 10; i++) assertFalse(reopened.returnedFromDetail(until - 1, start, until));
        for (int i = 0; i < 5; i++) assertFalse(reopened.returnedFromDetail(until, start, until));
        assertTrue(reopened.returnedFromDetail(until, start, until));
    }
}
