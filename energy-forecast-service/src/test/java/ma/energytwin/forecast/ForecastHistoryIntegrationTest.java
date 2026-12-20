package ma.energytwin.forecast;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** Exercises static, parameterized history SQL against real disposable PostgreSQL 17. */
@Testcontainers
class ForecastHistoryIntegrationTest {
    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17-alpine")
            .withDatabaseName("forecast_history_it")
            .withUsername("forecast_it")
            .withPassword("forecast_it");

    private static final Instant HOUR = Instant.parse("2026-12-20T10:00:00Z");
    private JdbcClient jdbc;
    private ForecastHistory history;

    @BeforeEach
    void prepare() {
        var dataSource = new DriverManagerDataSource();
        dataSource.setUrl(POSTGRES.getJdbcUrl());
        dataSource.setUsername(POSTGRES.getUsername());
        dataSource.setPassword(POSTGRES.getPassword());
        Flyway.configure().dataSource((DataSource) dataSource).load().migrate();
        jdbc = JdbcClient.create(dataSource);
        jdbc.sql("TRUNCATE TABLE forecast_evaluations, forecast_runs").update();
        history = new ForecastHistory(jdbc);
    }

    @Test
    void listAndDetailFilterWithNullableAndTypedParameters() {
        UUID meterA = UUID.randomUUID();
        UUID meterB = UUID.randomUUID();
        UUID first = insertRun(meterA, "lstm-v4", HOUR, "0.8");
        insertRun(meterA, "lstm-v4", HOUR.plusSeconds(3600), "0.9");
        insertRun(meterB, "lstm-v4", HOUR, "1.0");

        assertEquals(3, history.list(null, null, null, 0, 10).totalElements());
        assertEquals(2, history.list(meterA, null, null, 0, 10).totalElements());
        assertEquals(1, history.list(meterA, HOUR, HOUR.plusSeconds(3600), 0, 10).totalElements());
        assertEquals(0, history.list(meterA, HOUR.plusSeconds(7200), null, 0, 10).totalElements());
        assertEquals(1, history.list(null, HOUR.plusSeconds(3600), null, 0, 10).totalElements());
        assertEquals(first, history.find(first).orElseThrow().id());
        assertTrue(history.find(UUID.randomUUID()).isEmpty());
    }

    @Test
    void comparePairsOnlyEquivalentEvaluatedForecasts() {
        UUID meter = UUID.randomUUID();
        UUID otherMeter = UUID.randomUUID();
        UUID observed = UUID.randomUUID();
        UUID lstm = insertRun(meter, "lstm-v4", HOUR, "1.400000");
        UUID attention = insertRun(meter, "attention-lstm-v4", HOUR, "1.350000");
        insertRun(otherMeter, "lstm-v4", HOUR, "4.000000");
        evaluate(lstm, observed, "1.000000");
        evaluate(attention, observed, "1.000000");

        var results = history.compare(null, null, null);
        assertEquals(1, results.size());
        assertEquals(1, results.getFirst().sampleCount());
        assertEquals(0, results.getFirst().lstm().maeKwh().compareTo(new BigDecimal("0.4")));
        assertEquals(0, results.getFirst().lstmAttention().maeKwh().compareTo(new BigDecimal("0.35")));
        assertEquals(1, history.compare(meter, null, null).size());
        assertTrue(history.compare(otherMeter, null, null).isEmpty());
        assertTrue(history.compare(meter, HOUR.plusSeconds(3600), null).isEmpty());
    }

    private UUID insertRun(UUID meter, String model, Instant hour, String predicted) {
        UUID id = UUID.randomUUID();
        jdbc.sql("""
                INSERT INTO forecast_runs
                    (id, request_key, meter_id, model_id, model_version, forecast_for, window_start,
                     window_end, input_hash, status, predicted_kwh, latency_ms)
                VALUES (:id, :requestKey, :meter, :model, 'v4', :target, :start, :end,
                        'test-hash', 'SUCCEEDED', :predicted, 25)
                """)
                .param("id", id).param("requestKey", id.toString())
                .param("meter", meter).param("model", model)
                .param("target", hour.atOffset(ZoneOffset.UTC))
                .param("start", hour.minusSeconds(86400).atOffset(ZoneOffset.UTC))
                .param("end", hour.minusSeconds(3600).atOffset(ZoneOffset.UTC))
                .param("predicted", new BigDecimal(predicted))
                .update();
        return id;
    }

    private void evaluate(UUID run, UUID observation, String actual) {
        jdbc.sql("""
                INSERT INTO forecast_evaluations
                    (run_id, source_observation_id, actual_kwh, absolute_error, squared_error)
                VALUES (:id, :observation, :actual, 0, 0)
                """)
                .param("id", run).param("observation", observation)
                .param("actual", new BigDecimal(actual)).update();
    }
}