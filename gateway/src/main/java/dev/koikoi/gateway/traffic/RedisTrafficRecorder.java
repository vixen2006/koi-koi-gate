package dev.koikoi.gateway.traffic;

import java.nio.charset.StandardCharsets;
import java.security.InvalidKeyException;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

@Component
public class RedisTrafficRecorder {

    private static final String SCRIPT_SOURCE = """
            local time = redis.call('TIME')
            local now = tonumber(time[1]) * 1000 + math.floor(tonumber(time[2]) / 1000)
            local result = {tostring(now)}
            local ttl = tonumber(ARGV[1])
            local path_fingerprint = ARGV[2]
            local user_agent_present = tonumber(ARGV[3])
            local accept_language_present = tonumber(ARGV[4])
            local header_count = tonumber(ARGV[5])
            local ewma_alpha = tonumber(ARGV[6])

            for index = 1, #KEYS, 2 do
                local state_key = KEYS[index]
                local paths_key = KEYS[index + 1]
                local previous = tonumber(redis.call('HGET', state_key, 'lastRequestAt'))
                local requests = redis.call('HINCRBY', state_key, 'requestCount', 1)
                local gap_count = tonumber(redis.call('HGET', state_key, 'gapCount') or '0')
                local prior_gap_sum = tonumber(redis.call('HGET', state_key, 'gapSum') or '0')
                local prior_gap_square_sum = tonumber(redis.call('HGET', state_key, 'gapSquareSum') or '0')
                local ewma_gap = tonumber(redis.call('HGET', state_key, 'ewmaGapMillis') or '0')
                local last_gap = tonumber(redis.call('HGET', state_key, 'lastGapMillis') or '0')
                local last_gap_z_score = tonumber(redis.call('HGET', state_key, 'lastGapZScore') or '0')

                if previous then
                    local gap = math.max(0, now - previous)
                    local z_score = 0
                    if gap_count >= 2 then
                        local prior_mean = prior_gap_sum / gap_count
                        local prior_variance = math.max(
                            0,
                            prior_gap_square_sum / gap_count - prior_mean * prior_mean)
                        local prior_standard_deviation = math.sqrt(prior_variance)
                        if prior_standard_deviation > 0 then
                            z_score = (gap - prior_mean) / prior_standard_deviation
                        elseif gap < prior_mean then
                            z_score = -8
                        elseif gap > prior_mean then
                            z_score = 8
                        end
                    end
                    if gap_count == 0 then
                        ewma_gap = gap
                    else
                        ewma_gap = ewma_alpha * gap + (1 - ewma_alpha) * ewma_gap
                    end
                    last_gap = gap
                    last_gap_z_score = math.max(-8, math.min(8, z_score))
                    redis.call('HSET', state_key, 'ewmaGapMillis', ewma_gap)
                    redis.call('HSET', state_key, 'lastGapMillis', last_gap)
                    redis.call('HSET', state_key, 'lastGapZScore', last_gap_z_score)
                    gap_count = redis.call('HINCRBY', state_key, 'gapCount', 1)
                    redis.call('HINCRBYFLOAT', state_key, 'gapSum', gap)
                    redis.call('HINCRBYFLOAT', state_key, 'gapSquareSum', gap * gap)
                end

                redis.call('HSET', state_key, 'lastRequestAt', now)
                local user_agents = redis.call('HINCRBY', state_key, 'userAgentPresentCount', user_agent_present)
                local accept_languages = redis.call('HINCRBY', state_key, 'acceptLanguagePresentCount', accept_language_present)
                local header_sum = redis.call('HINCRBY', state_key, 'headerCountSum', header_count)
                redis.call('PFADD', paths_key, path_fingerprint)

                local gap_sum = tonumber(redis.call('HGET', state_key, 'gapSum') or '0')
                local gap_square_sum = tonumber(redis.call('HGET', state_key, 'gapSquareSum') or '0')
                local mean_gap = 0
                local gap_variance = 0
                if gap_count > 0 then
                    mean_gap = gap_sum / gap_count
                    gap_variance = math.max(0, gap_square_sum / gap_count - mean_gap * mean_gap)
                end

                table.insert(result, tostring(requests))
                table.insert(result, tostring(gap_count))
                table.insert(result, tostring(mean_gap))
                table.insert(result, tostring(gap_variance))
                table.insert(result, tostring(redis.call('PFCOUNT', paths_key)))
                table.insert(result, tostring(user_agents / requests))
                table.insert(result, tostring(accept_languages / requests))
                table.insert(result, tostring(header_sum / requests))
                table.insert(result, tostring(ewma_gap))
                table.insert(result, tostring(last_gap))
                table.insert(result, tostring(last_gap_z_score))

                redis.call('EXPIRE', state_key, ttl)
                redis.call('EXPIRE', paths_key, ttl)
            end

            return result
            """;
    private static final DefaultRedisScript<List> RECORD_SCRIPT =
            new DefaultRedisScript<>(SCRIPT_SOURCE, List.class);

    private final ReactiveStringRedisTemplate redisTemplate;
    private final long counterTtlSeconds;
    private final double ewmaAlpha;
    private final byte[] hashSecret;

    public RedisTrafficRecorder(
            ReactiveStringRedisTemplate redisTemplate,
            @Value("${koikoi.traffic.counter-ttl-seconds:1800}") long counterTtlSeconds,
            @Value("${koikoi.traffic.ewma-alpha:0.2}") double ewmaAlpha,
            @Value("${koikoi.traffic.hash-secret}") String hashSecret) {
        if (counterTtlSeconds <= 0) {
            throw new IllegalArgumentException("Traffic counter TTL must be positive");
        }
        if (!Double.isFinite(ewmaAlpha) || ewmaAlpha <= 0 || ewmaAlpha > 1) {
            throw new IllegalArgumentException("EWMA alpha must be greater than 0 and at most 1");
        }
        if (hashSecret == null || hashSecret.isBlank()) {
            throw new IllegalArgumentException("Traffic counter hash secret must be configured");
        }
        this.redisTemplate = redisTemplate;
        this.counterTtlSeconds = counterTtlSeconds;
        this.ewmaAlpha = ewmaAlpha;
        this.hashSecret = hashSecret.getBytes(StandardCharsets.UTF_8);
    }

    public Mono<TrafficSnapshot> record(TrafficEvent event) {
        if (event.headerCount() < 0) {
            return Mono.error(new IllegalArgumentException("Header count cannot be negative"));
        }

        List<ScopedIdentity> identities = identities(event);
        List<String> keys = new ArrayList<>(identities.size() * 2);
        for (ScopedIdentity identity : identities) {
            String baseKey = "koikoi:traffic:"
                    + identity.scope().name().toLowerCase()
                    + ":"
                    + keyedHash(identity.value());
            keys.add(baseKey + ":state");
            keys.add(baseKey + ":paths");
        }

        return redisTemplate.execute(
                        RECORD_SCRIPT,
                        keys,
                        Long.toString(counterTtlSeconds),
                        keyedHash(normalizePath(event.path())),
                        event.userAgentPresent() ? "1" : "0",
                        event.acceptLanguagePresent() ? "1" : "0",
                        Integer.toString(event.headerCount()),
                        Double.toString(ewmaAlpha))
                .single()
                .map(result -> decode(result, identities));
    }

    private static List<ScopedIdentity> identities(TrafficEvent event) {
        List<ScopedIdentity> identities = new ArrayList<>(3);
        identities.add(new ScopedIdentity(TrafficScope.IP, event.clientIp()));
        addIdentity(identities, TrafficScope.SESSION, event.sessionId());
        addIdentity(identities, TrafficScope.API_KEY, event.apiKey());
        return identities;
    }

    private static void addIdentity(
            List<ScopedIdentity> identities,
            TrafficScope scope,
            String value) {
        if (value != null && !value.isBlank()) {
            identities.add(new ScopedIdentity(scope, value));
        }
    }

    private static TrafficSnapshot decode(List<?> result, List<ScopedIdentity> identities) {
        int valuesPerScope = 11;
        int expectedSize = 1 + identities.size() * valuesPerScope;
        if (result.size() != expectedSize) {
            throw new IllegalStateException("Redis returned an invalid traffic counter result");
        }

        long observedAt = asLong(result.get(0));
        Map<TrafficScope, TrafficSignals> scopes = new EnumMap<>(TrafficScope.class);
        int offset = 1;
        for (ScopedIdentity identity : identities) {
            TrafficSignals signals = new TrafficSignals(
                    asLong(result.get(offset)),
                    asLong(result.get(offset + 1)),
                    asDouble(result.get(offset + 2)),
                    asDouble(result.get(offset + 3)),
                    asLong(result.get(offset + 4)),
                    asDouble(result.get(offset + 5)),
                    asDouble(result.get(offset + 6)),
                    asDouble(result.get(offset + 7)),
                    asDouble(result.get(offset + 8)),
                    asDouble(result.get(offset + 9)),
                    asDouble(result.get(offset + 10)));
            scopes.put(identity.scope(), signals);
            offset += valuesPerScope;
        }
        return new TrafficSnapshot(observedAt, scopes);
    }

    private static long asLong(Object value) {
        return Long.parseLong(asText(value));
    }

    private static double asDouble(Object value) {
        return Double.parseDouble(asText(value));
    }

    private static String asText(Object value) {
        if (value instanceof byte[] bytes) {
            return new String(bytes, StandardCharsets.UTF_8);
        }
        return String.valueOf(value);
    }

    private static String normalizePath(String path) {
        if (path == null || path.isBlank()) {
            return "/";
        }
        return path.replaceAll("/[0-9]+(?=/|$)", "/:id")
                .replaceAll(
                        "/[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}(?=/|$)",
                        "/:id");
    }

    private String keyedHash(String value) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(hashSecret, "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException | InvalidKeyException exception) {
            throw new IllegalStateException("HMAC-SHA-256 is unavailable", exception);
        }
    }

    private record ScopedIdentity(TrafficScope scope, String value) {
    }
}
