package dev.koikoi.demoapi.decisions;

import jakarta.validation.Valid;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/_internal/decision-logs")
@Validated
public class DecisionLogController {

    private final DecisionLogService decisionLogService;
    private final byte[] internalToken;

    public DecisionLogController(
            DecisionLogService decisionLogService,
            @Value("${koikoi.decision-logs.internal-token:}") String internalToken) {
        if (internalToken == null || internalToken.getBytes(StandardCharsets.UTF_8).length < 32) {
            throw new IllegalArgumentException("Decision-log internal token must contain at least 32 bytes");
        }
        this.decisionLogService = decisionLogService;
        this.internalToken = internalToken.getBytes(StandardCharsets.UTF_8);
    }

    @PostMapping
    public ResponseEntity<Void> create(
            @RequestHeader(value = "X-Gateway-Internal-Token", required = false) String suppliedToken,
            @Valid @RequestBody DecisionLogRequest request) {
        if (suppliedToken == null
                || !MessageDigest.isEqual(
                        internalToken,
                        suppliedToken.getBytes(StandardCharsets.UTF_8))) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid gateway token");
        }
        decisionLogService.save(request);
        return ResponseEntity.status(HttpStatus.CREATED).build();
    }
}
