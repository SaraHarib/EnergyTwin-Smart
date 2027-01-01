package ma.energytwin.forecast;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
class ForecastHistory {
    private static final String SELECT_RUNS = """
            SELECT r.id, r.meter_id, r.model_id, r.model_version, r.issued_at, r.forecast_for,
                   r.window_start, r.window_end, r.input_hash, r.status, r.predicted_kwh,
                   r.latency_ms, r.error_code, e.actual_kwh, e.source_observation_id, e.evaluated_at
              FROM forecast_runs r LEFT JOIN forecast_evaluations e ON e.run_id = r.id
            """;
    private static final String SCORED_RUNS = """
            WITH latest AS (
                SELECT DISTINCT ON (r.model_id, r.model_version, r.meter_id, r.forecast_for, r.window_start, r.window_end)
                       r.model_id, r.model_version, r.meter_id, r.forecast_for, r.window_start, r.window_end,
                       r.id, r.issued_at, r.predicted_kwh, r.latency_ms, e.source_observation_id, e.actual_kwh
                  FROM forecast_runs r JOIN forecast_evaluations e ON e.run_id = r.id
            """;
    private static final String COMPARE_MODELS = """
                  AND r.status = 'SUCCEEDED' AND r.model_id IN ('lstm-v4', 'attention-lstm-v4')
                ORDER BY r.model_id, r.model_version, r.meter_id, r.forecast_for, r.window_start, r.window_end,
                         r.issued_at DESC, r.id DESC
            )
            SELECT a.model_version AS lstm_version, b.model_version AS attention_version, count(*) AS samples,
                   avg(abs(a.predicted_kwh - a.actual_kwh)) AS lstm_mae,
                   sqrt(avg(power(a.predicted_kwh - a.actual_kwh, 2))) AS lstm_rmse,
                   avg(a.latency_ms) AS lstm_latency,
                   avg(abs(b.predicted_kwh - b.actual_kwh)) AS attention_mae,
                   sqrt(avg(power(b.predicted_kwh - b.actual_kwh, 2))) AS attention_rmse,
                   avg(b.latency_ms) AS attention_latency
              FROM latest a JOIN latest b USING (meter_id, forecast_for, window_start, window_end, actual_kwh)
             WHERE a.model_id = 'lstm-v4' AND b.model_id = 'attention-lstm-v4'
               AND a.source_observation_id IS NOT DISTINCT FROM b.source_observation_id
             GROUP BY a.model_version, b.model_version
             ORDER BY a.model_version, b.model_version
            """;

    // Every SQL statement is static. Optional filters use typed bind parameters;
    // no user-provided value can become part of the SQL syntax.
    private static final String FILTER_SQL = """
             WHERE (CAST(:meterId AS uuid) IS NULL OR r.meter_id = CAST(:meterId AS uuid))
               AND (CAST(:from AS timestamptz) IS NULL OR r.forecast_for >= CAST(:from AS timestamptz))
               AND (CAST(:to AS timestamptz) IS NULL OR r.forecast_for < CAST(:to AS timestamptz))
            """;
    private static final String FILTER_METERS_SQL = """
             WHERE r.meter_id IN (:meterIds)
               AND (CAST(:from AS timestamptz) IS NULL OR r.forecast_for >= CAST(:from AS timestamptz))
               AND (CAST(:to AS timestamptz) IS NULL OR r.forecast_for < CAST(:to AS timestamptz))
            """;
    private static final String COUNT_RUNS = "SELECT count(*) FROM forecast_runs r\n" + FILTER_SQL;
    private static final String COUNT_RUNS_FOR_METERS = "SELECT count(*) FROM forecast_runs r\n" + FILTER_METERS_SQL;
    private static final String LIST_RUNS = SELECT_RUNS + FILTER_SQL
            + " ORDER BY r.forecast_for DESC, r.issued_at DESC, r.id DESC LIMIT :size OFFSET :offset";
    private static final String LIST_RUNS_FOR_METERS = SELECT_RUNS + FILTER_METERS_SQL
            + " ORDER BY r.forecast_for DESC, r.issued_at DESC, r.id DESC LIMIT :size OFFSET :offset";
    private static final String COMPARE_RUNS = SCORED_RUNS + FILTER_SQL + COMPARE_MODELS;
    private static final String COMPARE_RUNS_FOR_METERS = SCORED_RUNS + FILTER_METERS_SQL + COMPARE_MODELS;

    private final JdbcClient jdbc;

    ForecastHistory(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Page list(UUID meterId, Instant from, Instant to, int page, int size) {
        var parameters = filterParameters(meterId, from, to);
        long count = jdbc.sql(COUNT_RUNS)
                .params(parameters).query(Long.class).single();
        var runs = jdbc.sql(LIST_RUNS)
                .params(parameters).param("size", size).param("offset", (long) page * size)
                .query(ForecastHistory::mapRun).list();
        return new Page(runs, page, size, count, Math.ceilDiv(count, size));
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Page listForMeters(List<UUID> meterIds, Instant from, Instant to, int page, int size) {
        if (meterIds == null || meterIds.isEmpty()) {
            return new Page(List.of(), page, size, 0, 0);
        }
        var parameters = new LinkedHashMap<String, Object>();
        parameters.put("meterIds", meterIds);
        parameters.put("from", from == null ? null : from.atOffset(ZoneOffset.UTC));
        parameters.put("to", to == null ? null : to.atOffset(ZoneOffset.UTC));
        long count = jdbc.sql(COUNT_RUNS_FOR_METERS)
                .params(parameters).query(Long.class).single();
        var runs = jdbc.sql(LIST_RUNS_FOR_METERS)
                .params(parameters).param("size", size).param("offset", (long) page * size)
                .query(ForecastHistory::mapRun).list();
        return new Page(runs, page, size, count, Math.ceilDiv(count, size));
    }

    public Optional<Run> find(UUID id) {
        return jdbc.sql(SELECT_RUNS + " WHERE r.id = :id").param("id", id)
                .query(ForecastHistory::mapRun).optional();
    }

    Optional<Run> findByRequestKey(String requestKey) {
        return jdbc.sql(SELECT_RUNS + " WHERE r.request_key = :requestKey").param("requestKey", requestKey)
                .query(ForecastHistory::mapRun).optional();
    }

    public List<Comparison> compare(UUID meterId, Instant from, Instant to) {
        var parameters = filterParameters(meterId, from, to);
        return jdbc.sql(COMPARE_RUNS)
                .params(parameters).query((rs, rowNumber) -> new Comparison(rs.getLong("samples"),
                        metrics(rs, "lstm-v4", "lstm"), metrics(rs, "attention-lstm-v4", "attention"))).list();
    }

    public List<Comparison> compareForMeters(List<UUID> meterIds, Instant from, Instant to) {
        if (meterIds == null || meterIds.isEmpty()) {
            return List.of();
        }
        var parameters = new LinkedHashMap<String, Object>();
        parameters.put("meterIds", meterIds);
        parameters.put("from", from == null ? null : from.atOffset(ZoneOffset.UTC));
        parameters.put("to", to == null ? null : to.atOffset(ZoneOffset.UTC));
        return jdbc.sql(COMPARE_RUNS_FOR_METERS)
                .params(parameters).query((rs, rowNumber) -> new Comparison(rs.getLong("samples"),
                        metrics(rs, "lstm-v4", "lstm"), metrics(rs, "attention-lstm-v4", "attention"))).list();
    }

    private static Map<String, Object> filterParameters(UUID meterId, Instant from, Instant to) {
        var parameters = new LinkedHashMap<String, Object>();
        parameters.put("meterId", meterId);
        parameters.put("from", from == null ? null : from.atOffset(ZoneOffset.UTC));
        parameters.put("to", to == null ? null : to.atOffset(ZoneOffset.UTC));
        return parameters;
    }

    private static Metrics metrics(ResultSet rs, String id, String prefix) throws SQLException {
        return new Metrics(id, rs.getString(prefix + "_version"), rs.getBigDecimal(prefix + "_mae"),
                rs.getBigDecimal(prefix + "_rmse"), rs.getBigDecimal(prefix + "_latency"));
    }

    private static Run mapRun(ResultSet rs, int rowNumber) throws SQLException {
        return new Run(rs.getObject("id", UUID.class), rs.getObject("meter_id", UUID.class),
                rs.getString("model_id"), rs.getString("model_version"), instant(rs, "issued_at"),
                instant(rs, "forecast_for"), instant(rs, "window_start"), instant(rs, "window_end"),
                rs.getString("input_hash"), rs.getString("status"), rs.getBigDecimal("predicted_kwh"),
                rs.getObject("latency_ms", Long.class), rs.getString("error_code"),
                rs.getBigDecimal("actual_kwh"), rs.getObject("source_observation_id", UUID.class), instant(rs, "evaluated_at"));
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        OffsetDateTime value = rs.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }



    record Comparison(@JsonProperty("sample_count") long sampleCount, Metrics lstm,
                      @JsonProperty("lstm_attention") Metrics lstmAttention) {}

    record Metrics(@JsonProperty("model_id") String modelId, @JsonProperty("model_version") String modelVersion,
                   @JsonProperty("mae_kwh") BigDecimal maeKwh, @JsonProperty("rmse_kwh") BigDecimal rmseKwh,
                   @JsonProperty("average_latency_ms") BigDecimal averageLatencyMs) {}

    record Page(List<Run> forecasts, int page, int size,
                @JsonProperty("total_elements") long totalElements,
                @JsonProperty("total_pages") long totalPages) {}

    record Run(UUID id,
               @JsonProperty("meter_id") UUID meterId,
               @JsonProperty("model_id") String modelId,
               @JsonProperty("model_version") String modelVersion,
               @JsonProperty("issued_at") Instant issuedAt,
               @JsonProperty("forecast_for") Instant forecastFor,
               @JsonProperty("window_start") Instant windowStart,
               @JsonProperty("window_end") Instant windowEnd,
               @JsonProperty("input_hash") String inputHash,
               String status,
               @JsonProperty("predicted_kwh") BigDecimal predictedKwh,
               @JsonProperty("latency_ms") Long latencyMs,
               @JsonProperty("error_code") String errorCode,
               @JsonProperty("actual_kwh") BigDecimal actualKwh,
               @JsonProperty("source_observation_id") UUID sourceObservationId,
               @JsonProperty("evaluated_at") Instant evaluatedAt) {}
}
