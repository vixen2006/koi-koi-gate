package dev.koikoi.demoapi.decisions;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class DecisionLogAnonymizationJobTest {

    @Test
    void processesExpiredIdentitiesUntilTheFinalPartialBatch() {
        DecisionLogService decisionLogService = mock(DecisionLogService.class);
        when(decisionLogService.anonymizeExpiredBefore(any(Instant.class), eq(1000)))
                .thenReturn(1000, 17);
        DecisionLogAnonymizationJob job =
                new DecisionLogAnonymizationJob(decisionLogService, Duration.ofDays(30));

        job.anonymizeExpiredLogs();

        verify(decisionLogService, times(2))
                .anonymizeExpiredBefore(any(Instant.class), eq(1000));
    }
}
