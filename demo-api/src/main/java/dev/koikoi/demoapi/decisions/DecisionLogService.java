package dev.koikoi.demoapi.decisions;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.Timestamp;
import java.time.Instant;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
public class DecisionLogService {

    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;

    public DecisionLogService(JdbcTemplate jdbcTemplate, ObjectMapper objectMapper) {
        this.jdbcTemplate = jdbcTemplate;
        this.objectMapper = objectMapper;
    }

    public void save(DecisionLogRequest request) {
        String reasons;
        try {
            reasons = objectMapper.writeValueAsString(request.topReasons());
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Could not serialize decision reasons", exception);
        }

        jdbcTemplate.update(
                """
                INSERT INTO decision_logs (
                    decision_id, timestamp, client_ip, session_id, api_key_id,
                    bot_score, verdict, top_reasons, decider, model_version
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?::jsonb, ?, ?)
                ON CONFLICT (decision_id) DO NOTHING
                """,
                request.decisionId(),
                Timestamp.from(request.timestamp()),
                request.clientIp(),
                request.sessionId(),
                request.apiKeyId(),
                request.botScore(),
                request.verdict(),
                reasons,
                request.decider(),
                request.modelVersion());
    }

    public int anonymizeExpiredBefore(Instant cutoff, int batchSize) {
        if (cutoff == null || batchSize < 1) {
            throw new IllegalArgumentException("A cutoff and positive batch size are required");
        }

        return jdbcTemplate.update(
                """
                UPDATE decision_logs
                SET client_ip = NULL, session_id = NULL, api_key_id = NULL
                WHERE decision_id IN (
                    SELECT decision_id
                    FROM decision_logs
                    WHERE timestamp < ?
                      AND (client_ip IS NOT NULL OR session_id IS NOT NULL OR api_key_id IS NOT NULL)
                    ORDER BY timestamp ASC, decision_id ASC
                    LIMIT ?
                )
                """,
                Timestamp.from(cutoff),
                batchSize);
    }
}
