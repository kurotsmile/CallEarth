package com.carrot28.callearth;

final class AdFrequency {
    static final long MINUTE = 60_000L;
    static final int REWARD_MINUTES = 30;
    private final long firstEligible;
    private int views;

    AdFrequency(long started) {
        firstEligible = started + 2 * MINUTE;
    }

    boolean returnedFromDetail(long now, long lastAd, long quietUntil) {
        if (now < quietUntil) {
            views = 0;
            return false;
        }
        views = Math.min(6, views + 1);
        return views == 6 && now >= firstEligible && now - lastAd >= 5 * MINUTE;
    }

    void adShown() {
        views = 0;
    }

    long earnedUntil(long now) {
        views = 0;
        return now + REWARD_MINUTES * MINUTE;
    }
}
