package dev.koikoi.gateway.challenge;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.koikoi.gateway.scoring.BotScore;
import java.time.Instant;
import java.util.UUID;
import java.security.SecureRandom;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

@Service
public class ChallengeService {

    private static final String KEY_PREFIX = "koikoi:challenge:";
    private static final String GAME_PATH = "/_koi/";
    private static final int MAX_ID_COLLISION_RETRIES = 2;

    private final ReactiveStringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;
    private final ChallengeProperties properties;
    private final SecureRandom secureRandom = new SecureRandom();

    public ChallengeService(
            ReactiveStringRedisTemplate redisTemplate,
            ObjectMapper objectMapper,
            ChallengeProperties properties) {
        properties.validate();
        this.redisTemplate = redisTemplate;
        this.objectMapper = objectMapper;
        this.properties = properties;
    }

    public Mono<ChallengeResponse> issue(BotScore botScore, int roundCount) {
        if (botScore == null) {
            return Mono.error(new IllegalArgumentException("Bot score is required to issue a challenge"));
        }
        if (roundCount != 2 && roundCount != 3) {
            return Mono.error(new IllegalArgumentException("Challenge must contain two or three rounds"));
        }

        return persistNewState(roundCount, 0)
                .map(state -> new ChallengeResponse(
                        state.id(),
                        botScore.botScore(),
                        botScore.topReasons(),
                        GAME_PATH));
    }

    public Mono<ChallengeState> find(String challengeId) {
        String normalizedId = normalizeId(challengeId);
        if (normalizedId == null) {
            return Mono.empty();
        }
        return redisTemplate.opsForValue()
                .get(KEY_PREFIX + normalizedId)
                .map(this::deserialize);
    }

    private Mono<ChallengeState> persistNewState(int roundCount, int collisionRetries) {
        ChallengeState state = new ChallengeState(
                UUID.randomUUID().toString(),
                ChallengeStatus.ACTIVE,
                1,
                roundCount,
                Instant.now().plus(properties.getTtl()),
                secureRandom.nextInt(1_000_000));
        String serialized;
        try {
            serialized = objectMapper.writeValueAsString(state);
        } catch (JsonProcessingException exception) {
            return Mono.error(new IllegalStateException("Could not serialize challenge state", exception));
        }

        return redisTemplate.opsForValue()
                .setIfAbsent(KEY_PREFIX + state.id(), serialized, properties.getRetention())
                .flatMap(created -> {
                    if (Boolean.TRUE.equals(created)) {
                        return Mono.just(state);
                    }
                    if (collisionRetries >= MAX_ID_COLLISION_RETRIES) {
                        return Mono.error(new IllegalStateException(
                                "Could not allocate a unique challenge ID"));
                    }
                    return Mono.defer(() -> persistNewState(roundCount, collisionRetries + 1));
                })
                .switchIfEmpty(Mono.error(new IllegalStateException(
                        "Redis did not report whether challenge state was stored")));
    }

    private ChallengeState deserialize(String serialized) {
        try {
            return objectMapper.readValue(serialized, ChallengeState.class);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Redis contains invalid challenge state", exception);
        }
    }

    private static String normalizeId(String challengeId) {
        if (challengeId == null || challengeId.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(challengeId).toString();
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }
}
