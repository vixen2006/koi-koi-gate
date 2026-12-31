package dev.koikoi.gateway.traffic;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import reactor.core.publisher.Flux;

class ApiKeyRateLimiterTest {

    @Test
    void appliesTheConfiguredLimitUsingAtomicRedisCounters() {
        ReactiveStringRedisTemplate redisTemplate = mock(ReactiveStringRedisTemplate.class);
        when(redisTemplate.execute(any(RedisScript.class), anyList(), any(Object[].class)))
                .thenReturn(Flux.just(1L), Flux.just(2L));
        ApiKeyProperties properties = new ApiKeyProperties();
        properties.setMaxRequests(1);
        properties.setWindowSeconds(60);
        ApiKeyRateLimiter rateLimiter = new ApiKeyRateLimiter(redisTemplate, properties);

        ApiKeyRateLimitResult first = rateLimiter.check("a".repeat(64)).block();
        ApiKeyRateLimitResult second = rateLimiter.check("a".repeat(64)).block();

        assertThat(first).isNotNull();
        assertThat(first.allowed()).isTrue();
        assertThat(first.retryAfterSeconds()).isBetween(1L, 60L);
        assertThat(second).isNotNull();
        assertThat(second.allowed()).isFalse();
        assertThat(second.retryAfterSeconds()).isBetween(1L, 60L);
        verify(redisTemplate, times(2))
                .execute(any(RedisScript.class), anyList(), any(Object[].class));
    }
}
