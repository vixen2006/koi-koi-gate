package dev.koikoi.demoapi.decisions;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record DecisionLogRequest(
        @NotNull UUID decisionId,
        @NotNull Instant timestamp,
        @Size(max = 64) String clientIp,
        @NotBlank @Size(max = 64) String sessionId,
        @Pattern(regexp = "[0-9a-fA-F]{64}") String apiKeyId,
        @NotNull @DecimalMin("0.0") @DecimalMax("1.0") Double botScore,
        @NotBlank @Pattern(regexp = "PASS|CHALLENGE|BLOCK|THROTTLE") String verdict,
        @NotNull @Size(min = 1, max = 3) List<@NotBlank @Size(max = 200) String> topReasons,
        @NotBlank @Pattern(regexp = "RULES|MODEL|MODEL_FALLBACK|API_KEY") String decider,
        @Size(max = 100) String modelVersion) {

    public DecisionLogRequest {
        if (topReasons != null) {
            topReasons = List.copyOf(topReasons);
        }
    }
}
