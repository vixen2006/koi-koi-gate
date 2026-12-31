package dev.koikoi.gateway.traffic;

import java.time.Instant;
import java.util.List;
import java.util.regex.Pattern;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

@Component
public class ApiKeyRateLimiter {

    private static final Pattern SHA256_HEX = Pattern.compile("[0-9a-f]{64}");
    private static final DefaultRedisScript<Long> INCREMENT_SCRIPT = new DefaultRedisScript<>(
            """
                    local count = redis.call('INCR', KEYS[1])
                    if count == 1 then
                        redis.call('EXPIRE', KEYS[1], ARGV[1])
                    end
                    return count
                    """,
            Long.class);

    private final ReactiveStringRedisTemplate redisTemplate;
    private final ApiKeyProperties properties;

    public ApiKeyRateLimiter(
            ReactiveStringRedisTemplate redisTemplate,
            ApiKeyProperties properties) {
        properties.validate();
        this.redisTemplate = redisTemplate;
        this.properties = properties;
    }

    public Mono<ApiKeyRateLimitResult> check(String keyFingerprint) {
        if (keyFingerprint == null || !SHA256_HEX.matcher(keyFingerprint).matches()) {
            return Mono.error(new IllegalArgumentException("A valid API-key fingerprint is required"));
        }

        long now = Instant.now().getEpochSecond();
        long windowSeconds = properties.getWindowSeconds();
        long window = Math.floorDiv(now, windowSeconds);
        long retryAfter = windowSeconds - Math.floorMod(now, windowSeconds);
        String redisKey = "koikoi:api-key:rate:" + keyFingerprint + ":" + window;

        return redisTemplate.execute(
                        INCREMENT_SCRIPT,
                        List.of(redisKey),
                        Long.toString(windowSeconds))
                .single()
                .map(count -> new ApiKeyRateLimitResult(
                        count <= properties.getMaxRequests(),
                        retryAfter));
    }
}
