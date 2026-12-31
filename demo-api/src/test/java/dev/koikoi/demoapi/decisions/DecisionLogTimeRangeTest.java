package dev.koikoi.demoapi.decisions;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import org.junit.jupiter.api.Test;

class DecisionLogTimeRangeTest {

    private static final Instant NOW = Instant.parse("2026-12-31T12:00:00Z");

    @Test
    void computesSupportedLookbacksAndLeavesAllTimeUnbounded() {
        assertThat(DecisionLogTimeRange.ALL_TIME.cutoffFrom(NOW)).isNull();
        assertThat(DecisionLogTimeRange.LAST_24_HOURS.cutoffFrom(NOW))
                .isEqualTo(Instant.parse("2026-12-30T12:00:00Z"));
        assertThat(DecisionLogTimeRange.LAST_7_DAYS.cutoffFrom(NOW))
                .isEqualTo(Instant.parse("2026-12-24T12:00:00Z"));
        assertThat(DecisionLogTimeRange.LAST_30_DAYS.cutoffFrom(NOW))
                .isEqualTo(Instant.parse("2026-12-01T12:00:00Z"));
    }
}
