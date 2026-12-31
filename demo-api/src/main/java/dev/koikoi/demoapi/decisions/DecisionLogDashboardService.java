package dev.koikoi.demoapi.decisions;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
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
        String trendExpression = switch (range) {
            case LAST_24_HOURS -> "hour";
            case LAST_7_DAYS, LAST_30_DAYS, ALL_TIME -> "day";
        };
        Map<Instant, LinkedHashMap<String, Long>> trendBuckets = new LinkedHashMap<>();
        String trendSql =
                "SELECT date_trunc('" + trendExpression + "', timestamp) AS bucket, "
                        + "verdict, COUNT(*) AS total "
                        + "FROM decision_logs"
                        + timeFilter
                        + " GROUP BY bucket, verdict ORDER BY bucket ASC";
        jdbcTemplate.query(
                trendSql,
                (RowCallbackHandler) resultSet -> {
                    Instant bucket = resultSet.getTimestamp("bucket").toInstant();
                    trendBuckets.computeIfAbsent(bucket, ignored -> new java.util.LinkedHashMap<>())
                            .put(resultSet.getString("verdict"), resultSet.getLong("total"));
                },
                timeParameters);
        List<DecisionLogTrendPoint> trends = trendBuckets.entrySet().stream()
                .map(entry -> new DecisionLogTrendPoint(entry.getKey(), entry.getValue()))
                .toList();

        return new DecisionLogDashboardResponse(
                totals.total(),
                totals.averageScore(),
                verdictCounts,
                recentDecisions,
                trends);
    }

    public String exportCsv(int limit, DecisionLogTimeRange range) {
        Instant cutoff = range.cutoffFrom(Instant.now());
        String timeFilter = cutoff == null ? "" : " WHERE timestamp >= ? ";
        Object[] parameters = cutoff == null
                ? new Object[] {limit}
                : new Object[] {Timestamp.from(cutoff), limit};
        List<DecisionLogSummary> decisions = jdbcTemplate.query(
                """
                SELECT decision_id, timestamp, bot_score, verdict, top_reasons::text AS top_reasons,
                       decider, model_version
                FROM decision_logs
                """ + timeFilter + """
                ORDER BY timestamp DESC, decision_id DESC
                LIMIT ?
                """,
                (resultSet, rowNum) -> toSummary(resultSet),
                parameters);

        StringBuilder csv = new StringBuilder(
                "decision_id,timestamp,bot_score,verdict,top_reasons,decider,model_version\n");
        for (DecisionLogSummary decision : decisions) {
            csv.append(csvField(decision.decisionId().toString())).append(',')
                    .append(csvField(decision.timestamp().toString())).append(',')
                    .append(csvField(Double.toString(decision.botScore()))).append(',')
                    .append(csvField(decision.verdict())).append(',')
                    .append(csvField(decision.topReasons().stream()
                            .collect(Collectors.joining("; ")))).append(',')
                    .append(csvField(decision.decider())).append(',')
                    .append(csvField(decision.modelVersion())).append('\n');
        }
        return csv.toString();
    }

    private String csvField(Object value) {
        String text = value == null ? "" : value.toString();
        if (text.indexOf(',') < 0 && text.indexOf('"') < 0 && text.indexOf('\n') < 0) {
            return text;
        }
        return "\"" + text.replace("\"", "\"\"") + "\"";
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
