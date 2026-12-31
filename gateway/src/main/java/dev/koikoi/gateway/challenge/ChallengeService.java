package dev.koikoi.gateway.challenge;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.koikoi.gateway.scoring.BotScore;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Mono;

@Service
public class ChallengeService {

    private static final String KEY_PREFIX = "koikoi:challenge:";
    private static final String GAME_PATH = "/_koi/";
    private static final int MAX_ID_COLLISION_RETRIES = 2;
    private static final int MAX_ATTEMPTS = 3;
    private static final RedisScript<Long> COMPARE_AND_SET = RedisScript.of(
            """
            if redis.call('GET', KEYS[1]) ~= ARGV[1] then
              return 0
            end
            redis.call('SET', KEYS[1], ARGV[2], 'PX', ARGV[3])
            return 1
            """,
            Long.class);
    private static final RedisScript<Long> COMPLETE_CHALLENGE = RedisScript.of(
            """
            if redis.call('GET', KEYS[1]) ~= ARGV[1] then
              return 0
            end
            if not redis.call('SET', KEYS[2], ARGV[4], 'PX', ARGV[5], 'NX') then
              return -1
            end
            redis.call('SET', KEYS[1], ARGV[2], 'PX', ARGV[3])
            return 1
            """,
            Long.class);

    private final ReactiveStringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;
    private final ChallengeProperties properties;
    private final PassTokenService passTokenService;
    private final ChallengeReplayVerifier replayVerifier = new ChallengeReplayVerifier();
    private final SecureRandom secureRandom = new SecureRandom();

    public ChallengeService(
            ReactiveStringRedisTemplate redisTemplate,
            ObjectMapper objectMapper,
            ChallengeProperties properties,
            PassTokenService passTokenService) {
        properties.validate();
        this.redisTemplate = redisTemplate;
        this.objectMapper = objectMapper;
        this.properties = properties;
        this.passTokenService = passTokenService;
    }

    public Mono<ChallengeResponse> issue(BotScore botScore, int roundCount, String bindingHash) {
        if (botScore == null) {
            return Mono.error(new IllegalArgumentException("Bot score is required to issue a challenge"));
        }
        if (roundCount != 2 && roundCount != 3) {
            return Mono.error(new IllegalArgumentException("Challenge must contain two or three rounds"));
        }
        if (bindingHash == null || bindingHash.isBlank()) {
            return Mono.error(new IllegalArgumentException("Challenge client binding is required"));
        }

        return persistNewState(botScore, roundCount, bindingHash, 0)
                .map(state -> new ChallengeResponse(
                        state.id(),
                        botScore.botScore(),
                        botScore.topReasons(),
                        GAME_PATH));
    }

    public Mono<ChallengeState> find(String challengeId, String bindingHash) {
        String normalizedId = normalizeId(challengeId);
        if (normalizedId == null) {
            return Mono.empty();
        }
        return loadState(normalizedId, 0)
                .map(StoredState::state)
                .flatMap(state -> {
                    if (!hasMatchingBinding(state, bindingHash)) {
                        return Mono.error(new ResponseStatusException(HttpStatus.NOT_FOUND, "Challenge not found"));
                    }
                    return Mono.just(state);
                });
    }

    public Mono<SolveOutcome> solve(String challengeId, SolveRequest request, String bindingHash) {
        String normalizedId = normalizeId(challengeId);
        if (normalizedId == null) {
            return Mono.error(new ResponseStatusException(HttpStatus.NOT_FOUND, "Challenge not found"));
        }
        return loadState(normalizedId, 0)
                .switchIfEmpty(Mono.error(
                        new ResponseStatusException(HttpStatus.NOT_FOUND, "Challenge not found")))
                .flatMap(stored -> solve(stored, request, bindingHash));
    }

    private Mono<ChallengeState> persistNewState(
            BotScore botScore,
            int roundCount,
            String bindingHash,
            int collisionRetries) {
        ChallengeState state = new ChallengeState(
                UUID.randomUUID().toString(),
                ChallengeStatus.ACTIVE,
                1,
                roundCount,
                Instant.now().plus(properties.getTtl()),
                secureRandom.nextInt(1_000_000),
                null,
                0,
                bindingHash,
                botScore.botScore(),
                botScore.topReasons());
        String serialized = serialize(state);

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
                    return Mono.defer(() -> persistNewState(
                            botScore,
                            roundCount,
                            bindingHash,
                            collisionRetries + 1));
                })
                .switchIfEmpty(Mono.error(new IllegalStateException(
                        "Redis did not report whether challenge state was stored")));
    }

    private Mono<SolveOutcome> solve(StoredState stored, SolveRequest request, String bindingHash) {
        ChallengeState state = stored.state();
        Instant now = Instant.now();
        if (state.status() != ChallengeStatus.ACTIVE || !state.expiresAt().isAfter(now)) {
            return Mono.error(new ResponseStatusException(HttpStatus.GONE, "Challenge is expired or already used"));
        }
        if (!hasMatchingBinding(state, bindingHash)) {
            return Mono.error(new ResponseStatusException(HttpStatus.NOT_FOUND, "Challenge not found"));
        }
        if (ChallengeReplayVerifier.roundTimedOut(state.roundStartedAt(), now)) {
            return Mono.error(new ResponseStatusException(HttpStatus.GONE, "Challenge round has expired"));
        }
        if (request == null || request.round() == null) {
            return Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST, "Round is required"));
        }
        if (request.round() < 1 || request.round() > 3) {
            return Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST, "Round is invalid"));
        }
        if (request.round() != state.round()) {
            return Mono.error(new ResponseStatusException(HttpStatus.CONFLICT, "Challenge round has advanced"));
        }
        if (state.attemptsUsed() >= MAX_ATTEMPTS) {
            return Mono.error(new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "Attempt limit reached"));
        }

        ChallengeReplayVerifier.Verification verification = replayVerifier.verify(
                state.seed(),
                state.round(),
                state.roundStartedAt(),
                now,
                request);
        int solvedRound = state.round();
        boolean complete = verification.solved() && solvedRound == state.roundCount();
        int attemptsUsed = verification.solved() ? 0 : state.attemptsUsed() + 1;
        boolean attemptsExhausted = !verification.solved() && attemptsUsed >= MAX_ATTEMPTS;
        ChallengeState updatedState;
        int attemptsRemaining;

        if (verification.solved() && !complete) {
            updatedState = new ChallengeState(
                    state.id(),
                    ChallengeStatus.ACTIVE,
                    solvedRound + 1,
                    state.roundCount(),
                    state.expiresAt(),
                    state.seed(),
                    now,
                    0,
                    state.bindingHash(),
                    state.botScore(),
                    state.reasons());
            attemptsRemaining = MAX_ATTEMPTS;
        } else if (complete) {
            updatedState = new ChallengeState(
                    state.id(),
                    ChallengeStatus.SOLVED,
                    solvedRound,
                    state.roundCount(),
                    state.expiresAt(),
                    state.seed(),
                    state.roundStartedAt(),
                    0,
                    state.bindingHash(),
                    state.botScore(),
                    state.reasons());
            attemptsRemaining = 0;
        } else {
            updatedState = new ChallengeState(
                    state.id(),
                    attemptsExhausted ? ChallengeStatus.USED : ChallengeStatus.ACTIVE,
                    solvedRound,
                    state.roundCount(),
                    state.expiresAt(),
                    state.seed(),
                    state.roundStartedAt(),
                    attemptsUsed,
                    state.bindingHash(),
                    state.botScore(),
                    state.reasons());
            attemptsRemaining = MAX_ATTEMPTS - attemptsUsed;
        }

        int roundsRemaining = state.roundCount() - solvedRound + (verification.solved() ? 0 : 1);
        if (complete) {
            if (state.reasons().isEmpty()) {
                return Mono.error(new ResponseStatusException(
                        HttpStatus.CONFLICT,
                        "Challenge does not contain the metadata required to issue a pass token"));
            }
            PreparedPassToken token = passTokenService.prepare(state.bindingHash());
            SolveResponse response = new SolveResponse(
                    true,
                    true,
                    solvedRound,
                    0,
                    attemptsRemaining,
                    updatedState.roundStartedAt(),
                    state.botScore(),
                    state.reasons(),
                    token.value(),
                    token.expiresIn());
            return completeIfUnchanged(stored, updatedState, token)
                    .flatMap(updated -> {
                        if (!updated) {
                            return Mono.error(new ResponseStatusException(
                                    HttpStatus.CONFLICT,
                                    "Challenge state changed while the round was being verified"));
                        }
                        return Mono.just(new SolveOutcome(response, HttpStatus.OK));
                    });
        }

        SolveResponse response = new SolveResponse(
                verification.solved(),
                false,
                solvedRound,
                roundsRemaining,
                attemptsRemaining,
                updatedState.roundStartedAt());
        return replaceIfUnchanged(stored, updatedState)
                .flatMap(updated -> {
                    if (!updated) {
                        return Mono.error(new ResponseStatusException(
                                HttpStatus.CONFLICT,
                                "Challenge state changed while the round was being verified"));
                    }
                    HttpStatus status = attemptsExhausted
                            ? HttpStatus.TOO_MANY_REQUESTS
                            : HttpStatus.OK;
                    return Mono.just(new SolveOutcome(response, status));
                });
    }

    private Mono<Boolean> completeIfUnchanged(
            StoredState stored,
            ChallengeState replacement,
            PreparedPassToken token) {
        return redisTemplate.execute(
                        COMPLETE_CHALLENGE,
                        List.of(
                                KEY_PREFIX + stored.state().id(),
                                passTokenService.redisKey(token.id())),
                        stored.serialized(),
                        serialize(replacement),
                        Long.toString(properties.getRetention().toMillis()),
                        token.bindingHash(),
                        Long.toString(token.expiresIn() * 1000L))
                .next()
                .flatMap(result -> {
                    if (result == 1L) {
                        return Mono.just(true);
                    }
                    if (result == -1L) {
                        return Mono.error(new IllegalStateException(
                                "Could not store pass token because its identifier already exists"));
                    }
                    return Mono.just(false);
                })
                .defaultIfEmpty(false);
    }

    private Mono<StoredState> loadState(String challengeId, int collisionRetries) {
        String key = KEY_PREFIX + challengeId;
        return redisTemplate.opsForValue()
                .get(key)
                .flatMap(serialized -> {
                    ChallengeState state = deserialize(serialized);
                    Instant now = Instant.now();
                    if (state.status() != ChallengeStatus.ACTIVE) {
                        return Mono.just(new StoredState(serialized, state));
                    }

                    if (!state.expiresAt().isAfter(now)
                            || ChallengeReplayVerifier.roundTimedOut(state.roundStartedAt(), now)) {
                        ChallengeState expiredState = new ChallengeState(
                                state.id(),
                                ChallengeStatus.EXPIRED,
                                state.round(),
                                state.roundCount(),
                                state.expiresAt(),
                                state.seed(),
                                state.roundStartedAt(),
                                state.attemptsUsed(),
                                state.bindingHash(),
                                state.botScore(),
                                state.reasons());
                        return replaceIfUnchanged(
                                        new StoredState(serialized, state),
                                        expiredState)
                                .flatMap(updated -> {
                                    if (updated) {
                                        return Mono.just(new StoredState(serialize(expiredState), expiredState));
                                    }
                                    if (collisionRetries >= MAX_ID_COLLISION_RETRIES) {
                                        return Mono.error(new ResponseStatusException(
                                                HttpStatus.CONFLICT,
                                                "Challenge state changed while it was being expired"));
                                    }
                                    return Mono.defer(() -> loadState(challengeId, collisionRetries + 1));
                                });
                    }
                    if (state.roundStartedAt() != null) {
                        return Mono.just(new StoredState(serialized, state));
                    }

                    ChallengeState startedState = new ChallengeState(
                            state.id(),
                            state.status(),
                            state.round(),
                            state.roundCount(),
                            state.expiresAt(),
                            state.seed(),
                            Instant.now(),
                            state.attemptsUsed(),
                            state.bindingHash(),
                            state.botScore(),
                            state.reasons());
                    return replaceIfUnchanged(
                                    new StoredState(serialized, state),
                                    startedState)
                            .flatMap(updated -> {
                                if (updated) {
                                    return Mono.just(new StoredState(serialize(startedState), startedState));
                                }
                                if (collisionRetries >= MAX_ID_COLLISION_RETRIES) {
                                    return Mono.error(new ResponseStatusException(
                                            HttpStatus.CONFLICT,
                                            "Challenge state changed while it was being loaded"));
                                }
                                return Mono.defer(() -> loadState(challengeId, collisionRetries + 1));
                            });
                });
    }

    private Mono<Boolean> replaceIfUnchanged(StoredState stored, ChallengeState replacement) {
        return redisTemplate.execute(
                        COMPARE_AND_SET,
                        List.of(KEY_PREFIX + stored.state().id()),
                        stored.serialized(),
                        serialize(replacement),
                        Long.toString(properties.getRetention().toMillis()))
                .next()
                .map(result -> result == 1L)
                .defaultIfEmpty(false);
    }

    private String serialize(ChallengeState state) {
        try {
            return objectMapper.writeValueAsString(state);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Could not serialize challenge state", exception);
        }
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

    private static boolean hasMatchingBinding(ChallengeState state, String bindingHash) {
        return state.bindingHash() != null
                && bindingHash != null
                && MessageDigest.isEqual(
                        state.bindingHash().getBytes(StandardCharsets.UTF_8),
                        bindingHash.getBytes(StandardCharsets.UTF_8));
    }

    private record StoredState(String serialized, ChallengeState state) {
    }
}
