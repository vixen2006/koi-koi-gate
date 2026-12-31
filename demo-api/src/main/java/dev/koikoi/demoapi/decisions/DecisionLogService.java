package dev.koikoi.demoapi.decisions;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.Timestamp;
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
}
