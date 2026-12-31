package dev.koikoi.demoapi.decisions;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.stereotype.Service;

@Service
public class DecisionLogDashboardService {

    private static final TypeReference<List<String>> REASONS_TYPE = new TypeReference<>() {};

    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;

    public DecisionLogDashboardService(JdbcTemplate jdbcTemplate, ObjectMapper objectMapper) {
        this.jdbcTemplate = jdbcTemplate;
        this.objectMapper = objectMapper;
    }

    public DecisionLogDashboardResponse getSummary(int limit, DecisionLogTimeRange range) {
        Instant cutoff = range.cutoffFrom(Instant.now());
        String timeFilter = cutoff == null ? "" : " WHERE timestamp >= ? ";
        Object[] timeParameters = cutoff == null
                ? new Object[0]
                : new Object[] {Timestamp.from(cutoff)};

        DashboardTotals totals = jdbcTemplate.queryForObject(
                """
                SELECT COUNT(*) AS total, COALESCE(AVG(bot_score), 0) AS average_score
                FROM decision_logs
                """ + timeFilter,
                (resultSet, rowNum) -> new DashboardTotals(
                        resultSet.getLong("total"),
                        resultSet.getDouble("average_score")),
                timeParameters);
        if (totals == null) {
            throw new IllegalStateException("Decision-log totals query returned no result");
        }

        Map<String, Long> verdictCounts = new HashMap<>();
        jdbcTemplate.query(
                """
                SELECT verdict, COUNT(*) AS total
                FROM decision_logs
                """ + timeFilter + " GROUP BY verdict",
                (RowCallbackHandler) resultSet -> verdictCounts.put(
                        resultSet.getString("verdict"),
                        resultSet.getLong("total")),
                timeParameters);
        List<DecisionLogSummary> recentDecisions = jdbcTemplate.query(
                """
                SELECT decision_id, timestamp, bot_score, verdict, top_reasons::text AS top_reasons,
                       decider, model_version
                FROM decision_logs
                """ + timeFilter + """
                ORDER BY timestamp DESC, decision_id DESC
                LIMIT ?
                """,
                (resultSet, rowNum) -> toSummary(resultSet),
                cutoff == null
                        ? new Object[] {limit}
                        : new Object[] {Timestamp.from(cutoff), limit});

        return new DecisionLogDashboardResponse(
                totals.total(),
                totals.averageScore(),
                verdictCounts,
                recentDecisions);
    }

    private DecisionLogSummary toSummary(ResultSet resultSet) throws SQLException {
        List<String> reasons;
        try {
            reasons = objectMapper.readValue(resultSet.getString("top_reasons"), REASONS_TYPE);
        } catch (JsonProcessingException exception) {
            throw new SQLException("Could not read decision-log reasons", exception);
        }
        return new DecisionLogSummary(
                resultSet.getObject("decision_id", UUID.class),
                resultSet.getTimestamp("timestamp").toInstant(),
                resultSet.getDouble("bot_score"),
                resultSet.getString("verdict"),
                reasons,
                resultSet.getString("decider"),
                resultSet.getString("model_version"));
    }

    private record DashboardTotals(long total, double averageScore) {
    }
}
