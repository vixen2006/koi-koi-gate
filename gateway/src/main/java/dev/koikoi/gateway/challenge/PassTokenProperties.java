package dev.koikoi.gateway.challenge;

import java.nio.charset.StandardCharsets;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "koikoi.tokens")
public class PassTokenProperties {

    private String signingSecret;
    private int ttlSeconds = 600;

    public void validate() {
        if (signingSecret == null
                || signingSecret.isBlank()
                || signingSecret.getBytes(StandardCharsets.UTF_8).length < 32) {
            throw new IllegalArgumentException("Pass-token signing secret must contain at least 32 bytes");
        }
        if (ttlSeconds < 1 || ttlSeconds > 3600) {
            throw new IllegalArgumentException("Pass-token TTL must be between 1 and 3600 seconds");
        }
    }

    public String getSigningSecret() {
        return signingSecret;
    }

    public void setSigningSecret(String signingSecret) {
        this.signingSecret = signingSecret;
    }

    public int getTtlSeconds() {
        return ttlSeconds;
    }

    public void setTtlSeconds(int ttlSeconds) {
        this.ttlSeconds = ttlSeconds;
    }
}
