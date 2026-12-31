package dev.koikoi.demoapi.decisions;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;

class DecisionLogServiceTest {

    @Test
    void persistsReasonsAsJsonAndBindsOnlyContractFields() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        when(jdbcTemplate.update(anyString(), any(Object[].class))).thenReturn(1);
        DecisionLogService service = new DecisionLogService(jdbcTemplate, new ObjectMapper());
        DecisionLogRequest request = new DecisionLogRequest(
                UUID.randomUUID(),
                Instant.parse("2026-12-30T15:03:42Z"),
                "198.51.100.7",
                "a".repeat(64),
                null,
                0.74,
                "CHALLENGE",
                List.of("Short request gaps"),
                "RULES",
                null);

        service.save(request);

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<Object[]> parameters = ArgumentCaptor.forClass(Object[].class);
        verify(jdbcTemplate).update(sql.capture(), parameters.capture());
        assertThat(sql.getValue()).contains("INSERT INTO decision_logs", "?::jsonb");
        assertThat(parameters.getValue()).hasSize(10);
        assertThat(parameters.getValue()[0]).isEqualTo(request.decisionId());
        assertThat(parameters.getValue()[3]).isEqualTo(request.sessionId());
        assertThat(parameters.getValue()[7]).isEqualTo("[\"Short request gaps\"]");
    }

    @Test
    void anonymizesOnlyExpiredIdentityFieldsInBoundedBatches() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        when(jdbcTemplate.update(anyString(), any(Object[].class))).thenReturn(3);
        DecisionLogService service = new DecisionLogService(jdbcTemplate, new ObjectMapper());
        Instant cutoff = Instant.parse("2026-11-30T00:00:00Z");

        int anonymized = service.anonymizeExpiredBefore(cutoff, 500);

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<Object[]> parameters = ArgumentCaptor.forClass(Object[].class);
        verify(jdbcTemplate).update(sql.capture(), parameters.capture());
        assertThat(anonymized).isEqualTo(3);
        assertThat(sql.getValue())
                .contains("UPDATE decision_logs")
                .contains("SET client_ip = NULL, session_id = NULL, api_key_id = NULL")
                .contains("WHERE timestamp < ?")
                .contains("LIMIT ?");
        assertThat(parameters.getValue()).containsExactly(
                java.sql.Timestamp.from(cutoff),
                500);
    }
}
