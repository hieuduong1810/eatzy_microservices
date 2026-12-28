package com.eatzy.interaction.service;

import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;

/**
 * Old habits fade: a preference score loses a fifth at the start of every month. Nothing runs at that
 * moment; the loss is worked out from the last change, here when reading and in SQL when adding points.
 */
public final class ScoreDecay {
    /** Score as of now, before new points. The same rule as {@link #current}. */
    public static final String SQL =
            "TRUNCATE(score * POWER(0.8, GREATEST(0, COALESCE("
                    + "(YEAR(CURRENT_TIMESTAMP) - YEAR(last_updated)) * 12"
                    + " + MONTH(CURRENT_TIMESTAMP) - MONTH(last_updated), 0))), 0)";

    private ScoreDecay() {}

    public static int current(Integer score, Instant lastUpdated, Instant now) {
        if (score == null) return 0;
        if (lastUpdated == null) return score;
        long months = ChronoUnit.MONTHS.between(month(lastUpdated), month(now));
        return months <= 0 ? score : (int) (score * Math.pow(0.8, months));
    }

    private static YearMonth month(Instant at) {
        return YearMonth.from(at.atZone(ZoneOffset.UTC));
    }
}
