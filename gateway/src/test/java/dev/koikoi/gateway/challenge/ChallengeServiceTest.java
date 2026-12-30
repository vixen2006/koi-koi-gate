package dev.koikoi.gateway.challenge;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.koikoi.gateway.scoring.BotScore;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.mockito.ArgumentCaptor;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.data.redis.core.ReactiveValueOperations;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.http.HttpStatus;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

class ChallengeServiceTest {

    @Test
    void issuesPersistedChallengeWithPolicyRoundsAndWithoutExposingSeed() {
        ReactiveStringRedisTemplate redisTemplate = mock(ReactiveStringRedisTemplate.class);
        @SuppressWarnings("unchecked")
        ReactiveValueOperations<String, String> values = mock(ReactiveValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(values);
        when(values.setIfAbsent(anyString(), anyString(), any(Duration.class)))
                .thenReturn(Mono.just(true));

        ChallengeProperties properties = new ChallengeProperties();
        ChallengeService service = new ChallengeService(
                redisTemplate,
                new ObjectMapper().findAndRegisterModules(),
                properties);
        BotScore score = new BotScore(0.675, List.of("Unusually regular request timing"));

        ChallengeResponse response = service.issue(score, 2).block();

        assertThat(response).isNotNull();
        assertThat(response.challengeId()).isNotBlank();
        assertThat(response.botScore()).isEqualTo(0.675);
        assertThat(response.reasons()).containsExactly("Unusually regular request timing");
        assertThat(response.game()).isEqualTo("/_koi/");
        verify(values).setIfAbsent(
                eq("koikoi:challenge:" + response.challengeId()),
                anyString(),
                eq(properties.getRetention()));
    }

    @Test
    void returnsNoChallengeForMalformedIds() {
        ReactiveStringRedisTemplate redisTemplate = mock(ReactiveStringRedisTemplate.class);
        ChallengeService service = new ChallengeService(
                redisTemplate,
                new ObjectMapper().findAndRegisterModules(),
                new ChallengeProperties());

        assertThat(service.find("not-a-uuid").block()).isNull();
    }

    @Test
    void startsTheServerRoundClockOnTheFirstStateRead() throws JsonProcessingException {
        Instant now = Instant.now();
        ChallengeState state = new ChallengeState(
                "42a6b5d2-2d8e-4e77-9bf5-4f36f6e8c122",
                ChallengeStatus.ACTIVE,
                1,
                2,
                now.plusSeconds(600),
                814329,
                null,
                0);
        ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();
        String serialized = objectMapper.writeValueAsString(state);
        ReactiveStringRedisTemplate redisTemplate = mock(ReactiveStringRedisTemplate.class);
        @SuppressWarnings("unchecked")
        ReactiveValueOperations<String, String> values = mock(ReactiveValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(values);
        when(values.get("koikoi:challenge:" + state.id())).thenReturn(Mono.just(serialized));
        doReturn(Flux.just(1L)).when(redisTemplate)
                .execute(any(RedisScript.class), any(), any(Object[].class));

        ChallengeService service = new ChallengeService(
                redisTemplate,
                objectMapper,
                new ChallengeProperties());

        ChallengeState started = service.find(state.id()).block();

        assertThat(started).isNotNull();
        assertThat(started.roundStartedAt()).isNotNull();
        assertThat(started.attemptsUsed()).isZero();
    }

    @Test
    void advancesTheRoundOnlyAfterAValidServerReplay() throws JsonProcessingException {
        Instant now = Instant.now();
        ChallengeState state = new ChallengeState(
                "42a6b5d2-2d8e-4e77-9bf5-4f36f6e8c122",
                ChallengeStatus.ACTIVE,
                1,
                2,
                now.plusSeconds(600),
                814329,
                now.minusSeconds(1),
                0);
        ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();
        String serialized = objectMapper.writeValueAsString(state);
        ReactiveStringRedisTemplate redisTemplate = mock(ReactiveStringRedisTemplate.class);
        @SuppressWarnings("unchecked")
        ReactiveValueOperations<String, String> values = mock(ReactiveValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(values);
        when(values.get("koikoi:challenge:" + state.id())).thenReturn(Mono.just(serialized));
        doReturn(Flux.just(1L)).when(redisTemplate)
                .execute(any(RedisScript.class), any(), any(Object[].class));

        ChallengeService service = new ChallengeService(
                redisTemplate,
                objectMapper,
                new ChallengeProperties());
        SolveRequest request = new SolveRequest(
                1,
                "mouse",
                List.of(
                        new PointerEvent(0, 730.0, 435.0, "pointerdown", "mouse"),
                        new PointerEvent(500, 470.0, 388.0, "pointermove", "mouse"),
                        new PointerEvent(1_000, 207.0, 342.0, "pointerup", "mouse")));

        SolveOutcome outcome = service.solve(state.id(), request).block();

        assertThat(outcome).isNotNull();
        assertThat(outcome.status()).isEqualTo(HttpStatus.OK);
        assertThat(outcome.response().solved()).isTrue();
        assertThat(outcome.response().roundsRemaining()).isEqualTo(1);
        ArgumentCaptor<Object[]> scriptArguments = ArgumentCaptor.forClass(Object[].class);
        verify(redisTemplate).execute(
                any(RedisScript.class),
                eq(List.of("koikoi:challenge:" + state.id())),
                scriptArguments.capture());
        ChallengeState updated = objectMapper.readValue(
                (String) scriptArguments.getValue()[1],
                ChallengeState.class);
        assertThat(updated.status()).isEqualTo(ChallengeStatus.ACTIVE);
        assertThat(updated.round()).isEqualTo(2);
        assertThat(updated.attemptsUsed()).isZero();
    }

    @Test
    void marksAChallengeUsedWhenItsFinalAttemptIsIncorrect() throws JsonProcessingException {
        Instant now = Instant.now();
        ChallengeState state = new ChallengeState(
                "42a6b5d2-2d8e-4e77-9bf5-4f36f6e8c122",
                ChallengeStatus.ACTIVE,
                1,
                2,
                now.plusSeconds(600),
                814329,
                now.minusSeconds(1),
                2);
        ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();
        String serialized = objectMapper.writeValueAsString(state);
        ReactiveStringRedisTemplate redisTemplate = mock(ReactiveStringRedisTemplate.class);
        @SuppressWarnings("unchecked")
        ReactiveValueOperations<String, String> values = mock(ReactiveValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(values);
        when(values.get("koikoi:challenge:" + state.id())).thenReturn(Mono.just(serialized));
        doReturn(Flux.just(1L)).when(redisTemplate)
                .execute(any(RedisScript.class), any(), any(Object[].class));

        ChallengeService service = new ChallengeService(
                redisTemplate,
                objectMapper,
                new ChallengeProperties());
        SolveRequest request = new SolveRequest(
                1,
                "mouse",
                List.of(
                        new PointerEvent(0, 495.0, 172.0, "pointerdown", "mouse"),
                        new PointerEvent(500, 350.0, 250.0, "pointermove", "mouse"),
                        new PointerEvent(1_000, 207.0, 342.0, "pointerup", "mouse")));

        SolveOutcome outcome = service.solve(state.id(), request).block();

        assertThat(outcome).isNotNull();
        assertThat(outcome.status()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
        assertThat(outcome.response().solved()).isFalse();
        assertThat(outcome.response().attemptsRemaining()).isZero();
        ArgumentCaptor<Object[]> scriptArguments = ArgumentCaptor.forClass(Object[].class);
        verify(redisTemplate).execute(
                any(RedisScript.class),
                eq(List.of("koikoi:challenge:" + state.id())),
                scriptArguments.capture());
        ChallengeState updated = objectMapper.readValue(
                (String) scriptArguments.getValue()[1],
                ChallengeState.class);
        assertThat(updated.status()).isEqualTo(ChallengeStatus.USED);
        assertThat(updated.attemptsUsed()).isEqualTo(3);
    }
}
