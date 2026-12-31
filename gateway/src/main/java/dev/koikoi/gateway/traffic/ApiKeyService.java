package dev.koikoi.gateway.traffic;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

@Service
public class ApiKeyService {

    private static final int MAX_KEY_LENGTH = 256;

    private final List<byte[]> acceptedKeyHashes;

    public ApiKeyService(ApiKeyProperties properties) {
        properties.validate();
        acceptedKeyHashes = properties.acceptedKeyHashes().stream()
                .map(HexFormat.of()::parseHex)
                .toList();
    }

    public Optional<String> authenticate(String presentedKey) {
        if (!StringUtils.hasText(presentedKey) || presentedKey.length() > MAX_KEY_LENGTH) {
            return Optional.empty();
        }

        byte[] presentedHash = sha256(presentedKey);
        for (byte[] acceptedHash : acceptedKeyHashes) {
            if (MessageDigest.isEqual(presentedHash, acceptedHash)) {
                return Optional.of(HexFormat.of().formatHex(presentedHash));
            }
        }
        return Optional.empty();
    }

    private static byte[] sha256(String value) {
        try {
            return MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }
}
