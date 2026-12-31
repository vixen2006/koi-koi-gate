package dev.koikoi.demoapi.decisions;

import java.time.Duration;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class DecisionLogAnonymizationJob {

    private static final Logger logger = LoggerFactory.getLogger(DecisionLogAnonymizationJob.class);
    private static final int BATCH_SIZE = 1000;

    private final DecisionLogService decisionLogService;
    private final Duration identityRetention;

    public DecisionLogAnonymizationJob(
            DecisionLogService decisionLogService,
            @Value("${koikoi.decision-logs.identity-retention:P30D}") Duration identityRetention) {
        if (identityRetention == null || identityRetention.isZero() || identityRetention.isNegative()) {
            throw new IllegalArgumentException("Decision-log identity retention must be positive");
        }
        this.decisionLogService = decisionLogService;
        this.identityRetention = identityRetention;
    }

    @Scheduled(fixedDelay = 3_600_000)
    public void anonymizeExpiredLogs() {
        Instant cutoff = Instant.now().minus(identityRetention);
        int batchSize;
        int anonymized = 0;
        do {
            batchSize = decisionLogService.anonymizeExpiredBefore(cutoff, BATCH_SIZE);
            anonymized += batchSize;
        } while (batchSize == BATCH_SIZE);

        if (anonymized > 0) {
            logger.info("Anonymized identity fields in {} expired decision logs", anonymized);
        }
    }
}
