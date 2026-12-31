package dev.koikoi.gateway.challenge;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import reactor.core.publisher.Flux;

class PassTokenServiceTest {

    private static final String SIGNING_SECRET = "pass-token-service-test-secret-at-least-32-bytes";

    @Test
    void bindsAClientToBothItsIpAndSession() {
        PassTokenService service = service(mock(ReactiveStringRedisTemplate.class), new PassTokenProperties());

        String original = service.bindingHash("203.0.113.10", "session-a");

        assertThat(original).isNotEqualTo(service.bindingHash("203.0.113.11", "session-a"));
        assertThat(original).isNotEqualTo(service.bindingHash("203.0.113.10", "session-b"));
        assertThat(original).matches("[-A-Za-z0-9_]{43}");
    }

    @Test
    void validatesAndConsumesTokenOnlyOnceForItsBoundClient() {
        ReactiveStringRedisTemplate redisTemplate = mock(ReactiveStringRedisTemplate.class);
        doReturn(Flux.just(1L))
                .doReturn(Flux.just(0L))
                .when(redisTemplate)
                .execute(any(RedisScript.class), any(), any(Object[].class));
        PassTokenService service = service(redisTemplate, new PassTokenProperties());
        String bindingHash = service.bindingHash("203.0.113.10", "session-a");
        PreparedPassToken token = service.prepare(bindingHash);

        assertThat(token.value().split("\\.", -1)).hasSize(3);
        assertThat(service.consume(token.value() + "tampered", bindingHash).block()).isFalse();
        assertThat(service.consume(token.value(), "another-client").block()).isFalse();
        assertThat(service.consume(token.value(), bindingHash).block()).isTrue();
        assertThat(service.consume(token.value(), bindingHash).block()).isFalse();
        verify(redisTemplate, times(2)).execute(
                any(RedisScript.class),
                eq(List.of("koikoi:pass-token:" + token.id())),
                eq(bindingHash));
    }

    @Test
    void rejectsExpiredTokenBeforeConsultingRedis() throws InterruptedException {
        ReactiveStringRedisTemplate redisTemplate = mock(ReactiveStringRedisTemplate.class);
        PassTokenProperties properties = new PassTokenProperties();
        properties.setTtlSeconds(1);
        PassTokenService service = service(redisTemplate, properties);
        String bindingHash = service.bindingHash("203.0.113.10", "session-a");
        PreparedPassToken token = service.prepare(bindingHash);

        Thread.sleep(1_100);

        assertThat(service.consume(token.value(), bindingHash).block()).isFalse();
        verifyNoInteractions(redisTemplate);
    }

    private static PassTokenService service(
            ReactiveStringRedisTemplate redisTemplate,
            PassTokenProperties properties) {
        properties.setSigningSecret(SIGNING_SECRET);
        return new PassTokenService(redisTemplate, new ObjectMapper(), properties);
    }
}
