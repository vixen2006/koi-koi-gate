package dev.koikoi.gateway.traffic;

public record ApiKeyRateLimitResult(boolean allowed, long retryAfterSeconds) {

    public ApiKeyRateLimitResult {
        if (retryAfterSeconds < 1) {
            throw new IllegalArgumentException("Retry-after must be at least one second");
        }
    }
}
