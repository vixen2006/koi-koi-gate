package dev.koikoi.demoapi.decisions;

import java.time.Duration;
import java.time.Instant;

public enum DecisionLogTimeRange {
    ALL_TIME(null),
    LAST_24_HOURS(Duration.ofHours(24)),
    LAST_7_DAYS(Duration.ofDays(7)),
    LAST_30_DAYS(Duration.ofDays(30));

    private final Duration lookback;

    DecisionLogTimeRange(Duration lookback) {
        this.lookback = lookback;
    }

    public Instant cutoffFrom(Instant now) {
        return lookback == null ? null : now.minus(lookback);
    }
}
