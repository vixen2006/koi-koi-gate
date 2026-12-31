package dev.koikoi.gateway.traffic;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import org.junit.jupiter.api.Test;

class ApiKeyServiceTest {

    @Test
    void authenticatesConfiguredKeysAndReturnsOnlyTheirFingerprint() {
        String key = "configured-api-key-secret-with-at-least-32-bytes";
        ApiKeyProperties properties = new ApiKeyProperties();
        properties.setAcceptedKeySha256(sha256(key));

        var fingerprint = new ApiKeyService(properties).authenticate(key);

        assertThat(fingerprint).contains(sha256(key));
    }

    @Test
    void rejectsMissingUnknownAndOversizedKeys() {
        ApiKeyProperties properties = new ApiKeyProperties();
        properties.setAcceptedKeySha256(sha256("configured-api-key-secret-with-at-least-32-bytes"));
        ApiKeyService service = new ApiKeyService(properties);

        assertThat(service.authenticate(null)).isEmpty();
        assertThat(service.authenticate("")).isEmpty();
        assertThat(service.authenticate("unknown-api-key")).isEmpty();
        assertThat(service.authenticate("a".repeat(257))).isEmpty();
    }

    @Test
    void rejectsMalformedConfiguredDigests() {
        ApiKeyProperties properties = new ApiKeyProperties();
        properties.setAcceptedKeySha256("not-a-sha256-digest");

        assertThatThrownBy(() -> new ApiKeyService(properties))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("64 hexadecimal characters");
    }

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new AssertionError("SHA-256 must be available", exception);
        }
    }
}
