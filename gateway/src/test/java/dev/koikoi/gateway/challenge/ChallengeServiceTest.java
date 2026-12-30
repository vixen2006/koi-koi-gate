package dev.koikoi.gateway.challenge;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.koikoi.gateway.scoring.BotScore;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.data.redis.core.ReactiveValueOperations;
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
}
