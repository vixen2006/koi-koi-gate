package dev.koikoi.gateway.challenge;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

@Service
public class PassTokenService {

    private static final String ISSUER = "koi-koi-gate";
    private static final String TOKEN_KEY_PREFIX = "koikoi:pass-token:";
    private static final String ALGORITHM = "HmacSHA256";
    private static final Base64.Encoder ENCODER = Base64.getUrlEncoder().withoutPadding();
    private static final Base64.Decoder DECODER = Base64.getUrlDecoder();
    private static final RedisScript<Long> CONSUME_TOKEN = RedisScript.of(
            """
            if redis.call('GET', KEYS[1]) ~= ARGV[1] then
              return 0
            end
            return redis.call('DEL', KEYS[1])
            """,
            Long.class);

    private final ReactiveStringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;
    private final PassTokenProperties properties;
    private final byte[] signingKey;

    public PassTokenService(
            ReactiveStringRedisTemplate redisTemplate,
            ObjectMapper objectMapper,
            PassTokenProperties properties) {
        properties.validate();
        this.redisTemplate = redisTemplate;
        this.objectMapper = objectMapper;
        this.properties = properties;
        this.signingKey = properties.getSigningSecret().getBytes(StandardCharsets.UTF_8);
    }

    public String bindingHash(String clientIp, String sessionId) {
        if (clientIp == null || clientIp.isBlank() || sessionId == null || sessionId.isBlank()) {
            throw new IllegalArgumentException("Client IP and session are required for pass-token binding");
        }
        return ENCODER.encodeToString(hmac(
                "binding-v1\u0000" + clientIp + "\u0000" + sessionId));
    }

    PreparedPassToken prepare(String bindingHash) {
        if (bindingHash == null || bindingHash.isBlank()) {
            throw new IllegalArgumentException("Pass-token binding is required");
        }

        String id = UUID.randomUUID().toString();
        long issuedAt = Instant.now().getEpochSecond();
        long expiresAt = issuedAt + properties.getTtlSeconds();
        String header = encodeJson(Map.of("alg", "HS256", "typ", "JWT"));
        String payload = encodeJson(Map.of(
                "iss", ISSUER,
                "sub", bindingHash,
                "jti", id,
                "iat", issuedAt,
                "exp", expiresAt));
        String unsignedToken = header + "." + payload;
        String token = unsignedToken + "." + ENCODER.encodeToString(hmac(unsignedToken));
        return new PreparedPassToken(token, id, bindingHash, properties.getTtlSeconds());
    }

    public Mono<Boolean> consume(String token, String expectedBindingHash) {
        TokenClaims claims = parse(token);
        if (claims == null
                || expectedBindingHash == null
                || !constantTimeEquals(claims.bindingHash(), expectedBindingHash)) {
            return Mono.just(false);
        }

        return redisTemplate.execute(
                        CONSUME_TOKEN,
                        List.of(redisKey(claims.id())),
                        expectedBindingHash)
                .next()
                .map(result -> result == 1L)
                .defaultIfEmpty(false);
    }

    String redisKey(String tokenId) {
        return TOKEN_KEY_PREFIX + tokenId;
    }

    private TokenClaims parse(String token) {
        if (token == null || token.length() > 4096) {
            return null;
        }
        String[] parts = token.split("\\.", -1);
        if (parts.length != 3) {
            return null;
        }

        try {
            JsonNode header = objectMapper.readTree(
                    new String(DECODER.decode(parts[0]), StandardCharsets.UTF_8));
            if (!"HS256".equals(text(header, "alg")) || !"JWT".equals(text(header, "typ"))) {
                return null;
            }
            byte[] suppliedSignature = DECODER.decode(parts[2]);
            byte[] expectedSignature = hmac(parts[0] + "." + parts[1]);
            if (!MessageDigest.isEqual(expectedSignature, suppliedSignature)) {
                return null;
            }

            JsonNode payload = objectMapper.readTree(
                    new String(DECODER.decode(parts[1]), StandardCharsets.UTF_8));
            String id = text(payload, "jti");
            String bindingHash = text(payload, "sub");
            long issuedAt = integer(payload, "iat");
            long expiresAt = integer(payload, "exp");
            long now = Instant.now().getEpochSecond();
            if (!ISSUER.equals(text(payload, "iss"))
                    || !isUuid(id)
                    || bindingHash == null
                    || issuedAt > now
                    || expiresAt <= now
                    || expiresAt <= issuedAt
                    || expiresAt - issuedAt != properties.getTtlSeconds()) {
                return null;
            }
            return new TokenClaims(id, bindingHash);
        } catch (IllegalArgumentException | JsonProcessingException exception) {
            return null;
        }
    }

    private String encodeJson(Object value) {
        try {
            return ENCODER.encodeToString(objectMapper.writeValueAsBytes(value));
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Could not serialize pass-token claims", exception);
        }
    }

    private byte[] hmac(String value) {
        try {
            Mac mac = Mac.getInstance(ALGORITHM);
            mac.init(new SecretKeySpec(signingKey, ALGORITHM));
            return mac.doFinal(value.getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException("Could not sign pass token", exception);
        }
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value != null && value.isTextual() ? value.textValue() : null;
    }

    private static long integer(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value != null && value.isIntegralNumber() ? value.longValue() : Long.MIN_VALUE;
    }

    private static boolean isUuid(String value) {
        try {
            UUID.fromString(value);
            return true;
        } catch (IllegalArgumentException | NullPointerException exception) {
            return false;
        }
    }

    private static boolean constantTimeEquals(String first, String second) {
        return MessageDigest.isEqual(
                first.getBytes(StandardCharsets.UTF_8),
                second.getBytes(StandardCharsets.UTF_8));
    }

    private record TokenClaims(String id, String bindingHash) {
    }
}
