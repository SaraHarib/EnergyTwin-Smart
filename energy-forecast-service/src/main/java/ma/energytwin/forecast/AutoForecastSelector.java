package ma.energytwin.forecast;

import java.time.Instant;
import java.time.ZoneOffset;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

@Service
class AutoForecastSelector {

    private final JdbcClient jdbc;

    AutoForecastSelector(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    Selection select(
        ForecastHistory.Run lstm,
        ForecastHistory.Run attention,
        Instant requestedAt
    ) {

        if (lstm == null && attention == null) {
            throw new IllegalArgumentException("No valid candidate");
        }

        if (lstm == null) {
            return new Selection(attention, "LSTM_UNAVAILABLE");
        }

        if (attention == null) {
            return new Selection(lstm, "ATTENTION_UNAVAILABLE");
        }

        if (!lstm.inputHash().equals(attention.inputHash())) {
            throw new IllegalStateException("Inconsistent input windows");
        }

        Instant cutoff = requestedAt.isBefore(lstm.forecastFor())
            ? requestedAt : lstm.forecastFor();

        var preferred = jdbc.sql("""
            WITH latest AS (
                SELECT DISTINCT ON (r.model_id, r.forecast_for)
                    r.model_id, r.forecast_for, r.input_hash,
                    r.predicted_kwh, e.actual_kwh,
                    e.source_observation_id
                FROM forecast_runs r
                JOIN forecast_evaluations e ON e.run_id = r.id
                WHERE r.meter_id = :meter
                  AND r.status = 'SUCCEEDED'
                  AND r.forecast_for < :target
                  AND e.evaluated_at <= :cutoff
                  AND r.issued_at < r.forecast_for + interval '1 hour'
                  AND (
                    (r.model_id = 'lstm-v4'
                       AND r.model_version = :lstmVersion)
                    OR
                    (r.model_id = 'attention-lstm-v4'
                       AND r.model_version = :attentionVersion)
                  )
                ORDER BY r.model_id, r.forecast_for,
                         r.issued_at DESC, r.id DESC
            )
            SELECT CASE
                WHEN avg(power(a.predicted_kwh-a.actual_kwh, 2))
                    < avg(power(b.predicted_kwh-b.actual_kwh, 2))
                THEN 'lstm-v4'
                WHEN avg(power(a.predicted_kwh-a.actual_kwh, 2))
                    > avg(power(b.predicted_kwh-b.actual_kwh, 2))
                THEN 'attention-lstm-v4'
                WHEN avg(abs(a.predicted_kwh-a.actual_kwh))
                    <= avg(abs(b.predicted_kwh-b.actual_kwh))
                THEN 'lstm-v4'
                ELSE 'attention-lstm-v4'
                END
            FROM latest a JOIN latest b
                ON a.forecast_for = b.forecast_for
                AND a.input_hash = b.input_hash
                AND a.source_observation_id = b.source_observation_id
                AND a.actual_kwh = b.actual_kwh
            WHERE a.model_id = 'lstm-v4'
              AND b.model_id = 'attention-lstm-v4'
            HAVING count(*) >= 30
            """)
            .param("meter", lstm.meterId())
            .param("target", lstm.forecastFor().atOffset(ZoneOffset.UTC))
            .param("cutoff", cutoff.atOffset(ZoneOffset.UTC))
            .param("lstmVersion", lstm.modelVersion())
            .param("attentionVersion", attention.modelVersion())
            .query(String.class)
            .optional();

        if (preferred.isEmpty()) {
            return new Selection(lstm, "INSUFFICIENT_HISTORY_DEFAULT");
        }

        return new Selection(
            "lstm-v4".equals(preferred.get()) ? lstm : attention,
            "HISTORICAL_RMSE_MAE"
        );
    }

    record Selection(ForecastHistory.Run run, String reason) {}
}