package dev.koikoi.gateway.challenge;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "koikoi.challenges")
public class ChallengeProperties {

    private Duration ttl = Duration.ofMinutes(10);
    private Duration retention = Duration.ofHours(1);

    public void validate() {
        if (ttl == null || ttl.isZero() || ttl.isNegative()) {
            throw new IllegalArgumentException("Challenge TTL must be positive");
        }
        if (retention == null || retention.compareTo(ttl) <= 0) {
            throw new IllegalArgumentException("Challenge retention must exceed its active TTL");
        }
    }

    public Duration getTtl() {
        return ttl;
    }

    public void setTtl(Duration ttl) {
        this.ttl = ttl;
    }

    public Duration getRetention() {
        return retention;
    }

    public void setRetention(Duration retention) {
        this.retention = retention;
    }
}
