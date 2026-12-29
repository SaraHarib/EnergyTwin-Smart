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
    private org.springframework.transaction.support.TransactionTemplate tx;

    @BeforeEach
    void prepare() {
        var dataSource = new DriverManagerDataSource();
        dataSource.setUrl(POSTGRES.getJdbcUrl());
        dataSource.setUsername(POSTGRES.getUsername());
        dataSource.setPassword(POSTGRES.getPassword());
        Flyway.configure().dataSource((DataSource) dataSource).load().migrate();
        jdbc = JdbcClient.create(dataSource);
        tx = new org.springframework.transaction.support.TransactionTemplate(
            new org.springframework.jdbc.datasource.DataSourceTransactionManager(dataSource)
        );
        jdbc.sql("TRUNCATE TABLE forecast_outbox, prediction_requests, forecast_evaluations, forecast_runs").update();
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


    @Test
    void asyncRequestAndOutboxAreIdempotent() {

        var service = new PredictionRequestService(jdbc);
        UUID meter = UUID.randomUUID();

        var request = new PredictionRequestApi.Request(meter, HOUR);

        var first = tx.execute(s -> service.create("async-test", request));
        var second = tx.execute(s -> service.create("async-test", request));

        assertEquals(first.requestId(), second.requestId());
        assertEquals("PENDING", first.status());
        assertTrue(first.historical());

        assertEquals(1L, jdbc.sql(
            "SELECT count(*) FROM prediction_requests"
        ).query(Long.class).single());

        assertEquals(1L, jdbc.sql(
            "SELECT count(*) FROM forecast_outbox"
        ).query(Long.class).single());
    }

    @Test
    void sameKeyWithDifferentMeterReturnsConflict() {

        var service = new PredictionRequestService(jdbc);

        tx.execute(s -> service.create(
            "conflict-key",
            new PredictionRequestApi.Request(UUID.randomUUID(), HOUR)
        ));

        var error = assertThrows(
            org.springframework.web.server.ResponseStatusException.class,
            () -> tx.execute(s -> service.create(
                "conflict-key",
                new PredictionRequestApi.Request(UUID.randomUUID(), HOUR)
            ))
        );

        assertEquals(409, error.getStatusCode().value());
    }

    @Test
    void outboxAndRequestRollbackTogether() {

        var service = new PredictionRequestService(jdbc);

        assertThrows(IllegalStateException.class, () ->
            tx.executeWithoutResult(s -> {
                service.create(
                    "rollback-key",
                    new PredictionRequestApi.Request(UUID.randomUUID(), HOUR)
                );

                throw new IllegalStateException("Simulated rollback");
            })
        );

        assertEquals(0L, jdbc.sql(
            "SELECT count(*) FROM prediction_requests"
        ).query(Long.class).single());

        assertEquals(0L, jdbc.sql(
            "SELECT count(*) FROM forecast_outbox"
        ).query(Long.class).single());
    }

    @Test
    void autoSelectionFallsBackWhenHistoryIsInsufficient() {

        UUID meter = UUID.randomUUID();

        var lstm = history.find(
            insertRun(meter, "lstm-v4", HOUR, "0.8")
        ).orElseThrow();

        var attention = history.find(
            insertRun(meter, "attention-lstm-v4", HOUR, "0.7")
        ).orElseThrow();

        var selected = new AutoForecastSelector(jdbc)
            .select(lstm, attention, HOUR);

        assertEquals(lstm.id(), selected.run().id());
        assertEquals("INSUFFICIENT_HISTORY_DEFAULT", selected.reason());
    }

    @Test
    void autoSelectionUsesComparableHistoricalErrors() {

        UUID meter = UUID.randomUUID();

        for (int i = 0; i < 30; i++) {

            Instant hour = HOUR.minusSeconds((i + 3L) * 3600);
            UUID observation = UUID.randomUUID();

            UUID lstm = insertRun(meter, "lstm-v4", hour, "2.0");
            UUID attention = insertRun(
                meter, "attention-lstm-v4", hour, "1.0"
            );

            evaluate(lstm, observation, "1.0");
            evaluate(attention, observation, "1.0");
        }

        jdbc.sql("""
            UPDATE forecast_runs SET issued_at = forecast_for
            """).update();

        jdbc.sql("""
            UPDATE forecast_evaluations e
            SET evaluated_at = r.forecast_for + interval '1 hour'
            FROM forecast_runs r WHERE r.id = e.run_id
            """).update();

        var lstm = history.find(
            insertRun(meter, "lstm-v4", HOUR, "0.8")
        ).orElseThrow();

        var attention = history.find(
            insertRun(meter, "attention-lstm-v4", HOUR, "1.2")
        ).orElseThrow();

        var selected = new AutoForecastSelector(jdbc)
            .select(lstm, attention, HOUR);

        assertEquals(attention.id(), selected.run().id());
        assertEquals("HISTORICAL_RMSE_MAE", selected.reason());
    }

    @Test
    void workerProcessesBothModelsOnlyOnceForDuplicateDelivery() {

        UUID meter = UUID.randomUUID();

        var service = new PredictionRequestService(jdbc);

        var request = tx.execute(s -> service.create(
            "worker-test",
            new PredictionRequestApi.Request(meter, HOUR)
        ));

        var lstm = history.find(
            insertRun(meter, "lstm-v4", HOUR, "0.8")
        ).orElseThrow();

        var attention = history.find(
            insertRun(meter, "attention-lstm-v4", HOUR, "0.7")
        ).orElseThrow();

        var execution = org.mockito.Mockito.mock(ForecastExecution.class);

        org.mockito.Mockito.when(execution.run(
            org.mockito.ArgumentMatchers.any(ForecastExecution.Request.class)
        )).thenAnswer(invocation -> {

            ForecastExecution.Request input = invocation.getArgument(0);

            return new ForecastExecution.Outcome(
                "lstm-v4".equals(input.modelId()) ? lstm : attention,
                true
            );
        });

        var worker = new ForecastAsyncWorker(
            jdbc, execution, new AutoForecastSelector(jdbc), tx, true
        );

        UUID eventId = jdbc.sql(
            "SELECT event_id FROM forecast_outbox"
        ).query(UUID.class).single();

        var message = org.springframework.amqp.core.MessageBuilder
            .withBody(new byte[0])
            .setMessageId(eventId.toString())
            .build();

        worker.consume(message);
        worker.consume(message);

        assertEquals(
            "COMPLETED", service.get(request.requestId()).status()
        );

        org.mockito.Mockito.verify(
            execution, org.mockito.Mockito.times(2)
        ).run(org.mockito.ArgumentMatchers.any(ForecastExecution.Request.class));
    }

    @Test
    void workerStopsAfterThreeFailedAttempts() {

        var service = new PredictionRequestService(jdbc);

        var request = tx.execute(s -> service.create(
            "retry-test",
            new PredictionRequestApi.Request(UUID.randomUUID(), HOUR)
        ));

        var execution = org.mockito.Mockito.mock(ForecastExecution.class);

        var worker = new ForecastAsyncWorker(
            jdbc, execution, new AutoForecastSelector(jdbc), tx, false
        );

        UUID eventId = jdbc.sql(
            "SELECT event_id FROM forecast_outbox"
        ).query(UUID.class).single();

        var message = org.springframework.amqp.core.MessageBuilder
            .withBody(new byte[0])
            .setMessageId(eventId.toString())
            .build();

        for (int attempt = 1; attempt <= 2; attempt++) {

            worker.consume(message);

            assertEquals(
                "PENDING", service.get(request.requestId()).status()
            );

            jdbc.sql("""
                UPDATE forecast_outbox SET next_attempt_at = now()
                """).update();
        }

        assertThrows(
            org.springframework.amqp.AmqpRejectAndDontRequeueException.class,
            () -> worker.consume(message)
        );

        assertEquals(
            "FAILED", service.get(request.requestId()).status()
        );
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