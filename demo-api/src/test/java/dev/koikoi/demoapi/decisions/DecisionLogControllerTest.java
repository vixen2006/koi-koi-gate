package dev.koikoi.demoapi.decisions;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

class DecisionLogControllerTest {

    private static final String INTERNAL_TOKEN =
            "decision-log-controller-test-internal-token";

    @Test
    void rejectsMissingOrInvalidInternalTokens() {
        DecisionLogService service = mock(DecisionLogService.class);
        DecisionLogController controller = new DecisionLogController(service, INTERNAL_TOKEN);

        assertThatThrownBy(() -> controller.create(null, request()))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(exception -> assertThat(((ResponseStatusException) exception).getStatusCode())
                        .isEqualTo(HttpStatus.UNAUTHORIZED));
        assertThatThrownBy(() -> controller.create("wrong-token", request()))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(exception -> assertThat(((ResponseStatusException) exception).getStatusCode())
                        .isEqualTo(HttpStatus.UNAUTHORIZED));
        verifyNoInteractions(service);
    }

    @Test
    void savesRecordsWithTheConfiguredInternalToken() {
        DecisionLogService service = mock(DecisionLogService.class);
        DecisionLogController controller = new DecisionLogController(service, INTERNAL_TOKEN);
        DecisionLogRequest request = request();

        var response = controller.create(INTERNAL_TOKEN, request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        verify(service).save(request);
    }

    private static DecisionLogRequest request() {
        return new DecisionLogRequest(
                UUID.randomUUID(),
                Instant.now(),
                "198.51.100.7",
                "a".repeat(64),
                null,
                0.42,
                "PASS",
                List.of("Request timing is typical"),
                "RULES",
                null);
    }
}
