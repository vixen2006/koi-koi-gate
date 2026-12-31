package dev.koikoi.gateway.traffic;

import java.util.Arrays;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "koikoi.api-keys")
public class ApiKeyProperties {

    private String acceptedKeySha256 = "";
    private int maxRequests = 60;
    private long windowSeconds = 60;

    public void validate() {
        if (maxRequests < 1) {
            throw new IllegalArgumentException("API-key rate limit must allow at least one request");
        }
        if (windowSeconds < 1 || windowSeconds > 86_400) {
            throw new IllegalArgumentException("API-key rate-limit window must be between 1 and 86400 seconds");
        }
        for (String hash : acceptedKeyHashes()) {
            if (!hash.matches("(?i)[0-9a-f]{64}")) {
                throw new IllegalArgumentException("Configured API-key SHA-256 hashes must contain 64 hexadecimal characters");
            }
        }
    }

    public List<String> acceptedKeyHashes() {
        if (acceptedKeySha256 == null || acceptedKeySha256.isBlank()) {
            return List.of();
        }
        return Arrays.stream(acceptedKeySha256.split(",", -1))
                .map(String::trim)
                .toList();
    }

    public String getAcceptedKeySha256() {
        return acceptedKeySha256;
    }

    public void setAcceptedKeySha256(String acceptedKeySha256) {
        this.acceptedKeySha256 = acceptedKeySha256;
    }

    public int getMaxRequests() {
        return maxRequests;
    }

    public void setMaxRequests(int maxRequests) {
        this.maxRequests = maxRequests;
    }

    public long getWindowSeconds() {
        return windowSeconds;
    }

    public void setWindowSeconds(long windowSeconds) {
        this.windowSeconds = windowSeconds;
    }
}
