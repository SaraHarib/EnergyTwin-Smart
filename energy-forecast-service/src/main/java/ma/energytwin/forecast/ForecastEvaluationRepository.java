package ma.energytwin.forecast;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Only the evaluation is mutable: archived forecasts are never modified. */
@Repository
class ForecastEvaluationRepository {
    private final JdbcClient jdbc;

    ForecastEvaluationRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    List<Pending> pending(int limit, int offset) {
        return jdbc.sql("""
                SELECT r.id, r.meter_id, r.forecast_for
                FROM forecast_runs r
                WHERE r.status = 'SUCCEEDED' AND r.predicted_kwh IS NOT NULL
                  AND r.forecast_for <= now() - interval '1 hour'
                  AND NOT EXISTS (SELECT 1 FROM forecast_evaluations e WHERE e.run_id = r.id)
                ORDER BY r.issued_at DESC, r.id DESC
                LIMIT :limit OFFSET :offset
                """)
                .param("limit", limit).param("offset", offset)
                .query((rs, index) -> new Pending(
                        rs.getObject("id", UUID.class),
                        rs.getObject("meter_id", UUID.class),
                        rs.getObject("forecast_for", OffsetDateTime.class).toInstant()))
                .list();
    }

    boolean insertOnce(Pending run, MeterActualObservationClient.Actual actual) {
        // Calculate errors from the archived value, not from a client-provided prediction.
        // The target hour, meter identity and successful state are rechecked in SQL.
        int inserted = jdbc.sql("""
                INSERT INTO forecast_evaluations
                    (run_id, source_observation_id, actual_kwh, absolute_error, squared_error)
                SELECT r.id, :observationId, :actualKwh,
                       abs(r.predicted_kwh - :actualKwh),
                       round(power(r.predicted_kwh - :actualKwh, 2), 8)
                FROM forecast_runs r
                WHERE r.id = :runId AND r.meter_id = :meterId
                  AND r.forecast_for = :forecastFor AND r.status = 'SUCCEEDED'
                  AND r.predicted_kwh IS NOT NULL
                ON CONFLICT (run_id) DO NOTHING
                """)
                .param("observationId", actual.id())
                .param("actualKwh", actual.consumptionKwh())
                .param("runId", run.id())
                .param("meterId", run.meterId())
                .param("forecastFor", run.forecastFor().atOffset(ZoneOffset.UTC))
                .update();
        return inserted == 1;
    }

    record Pending(UUID id, UUID meterId, Instant forecastFor) {}
}
