package ma.energytwin.forecast;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.server.ResponseStatusException;

class ForecastExecutionCoverageTest {
    private static final UUID METER = UUID.fromString(
            "6d7b6ba8-5c2b-449e-999f-71d5a6c44f68");
    private static final UUID RUN_ID = UUID.fromString(
            "aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee");
    private static final Instant TARGET =
            Instant.parse("2026-12-20T11:00:00Z");
    private static final Instant START =
            TARGET.minus(1872, ChronoUnit.HOURS);
    private static final String MODEL = "global-lightgbm-v5";
    private static final String VERSION = "global-test-v1";
    private static final String KEY = "global-coverage-test";

    private static final List<MeterObservationsClient.Observation> INPUT =
            IntStream.range(0, 1872).mapToObj(index ->
                    new MeterObservationsClient.Observation(
                            UUID.nameUUIDFromBytes(
                                    ("reading-" + index).getBytes(
                                            java.nio.charset.StandardCharsets.UTF_8)),
                            METER, START.plus(index, ChronoUnit.HOURS),
                            new BigDecimal("0.75")
                    )).toList();

    private static final List<Double> VALUES =
            INPUT.stream().map(row -> row.consumptionKwh().doubleValue()).toList();

    private static class Fixture {
        final FastApiForecastClient inference = mock(FastApiForecastClient.class);
        final MeterObservationsClient meters = mock(MeterObservationsClient.class);
        final ForecastHistory history = mock(ForecastHistory.class);
        final JdbcClient jdbc = mock(JdbcClient.class);
        final JdbcClient.StatementSpec sql =
                mock(JdbcClient.StatementSpec.class, RETURNS_SELF);
        @SuppressWarnings("unchecked")
        final JdbcClient.MappedQuerySpec<UUID> query =
                mock(JdbcClient.MappedQuerySpec.class);

        final ForecastExecution execution =
                new ForecastExecution(inference, meters, history, jdbc, true);

        Fixture() {
            when(inference.models()).thenReturn(List.of(
                    new FastApiForecastClient.Model(
                            MODEL, true, VERSION, 1872, true)));
            when(meters.globalHistory(METER, TARGET)).thenReturn(INPUT);
            when(jdbc.sql(anyString())).thenReturn(sql);
            when(sql.query(UUID.class)).thenReturn(query);
            when(query.optional()).thenReturn(Optional.of(RUN_ID));
        }

        void archive(String status, BigDecimal prediction) {
            var saved = new ForecastHistory.Run(
                    RUN_ID, METER, MODEL, VERSION, TARGET, TARGET,
                    START, TARGET, null, status, prediction,
                    1L, null, null, null, null);

            when(history.findByRequestKey(KEY)).thenReturn(Optional.empty());
            when(history.find(RUN_ID)).thenReturn(Optional.of(saved));
        }

        ForecastExecution.Request request() {
            return new ForecastExecution.Request(METER, MODEL, TARGET, KEY);
        }
    }

    @Test
    void globalModelUsesTrainingStartAndArchivesPrediction() {
        var f = new Fixture();
        f.archive("SUCCEEDED", new BigDecimal("0.82"));

        when(f.inference.predict(MODEL, TARGET, VALUES, START))
                .thenReturn(new FastApiForecastClient.Prediction(
                        MODEL, VERSION, TARGET, 0.82));

        var outcome = f.execution.run(f.request());

        assertTrue(outcome.created());
        assertEquals("SUCCEEDED", outcome.run().status());
        verify(f.meters).globalHistory(METER, TARGET);
        verify(f.inference).predict(MODEL, TARGET, VALUES, START);
        verify(f.sql).param("status", "SUCCEEDED");
    }

    @Test
    void invalidInferenceResponseIsArchivedAsFailure() {
        var f = new Fixture();
        f.archive("FAILED", null);

        when(f.inference.predict(MODEL, TARGET, VALUES, START))
                .thenReturn(new FastApiForecastClient.Prediction(
                        MODEL, "incorrect-version", TARGET, 0.82));

        var outcome = f.execution.run(f.request());

        assertEquals("FAILED", outcome.run().status());
        verify(f.sql).param("status", "FAILED");
        verify(f.sql).param("error", "INVALID_INFERENCE_RESPONSE");
    }

    @Test
    void unavailableInferenceIsArchivedAsFailure() {
        var f = new Fixture();
        f.archive("FAILED", null);

        when(f.inference.predict(MODEL, TARGET, VALUES, START))
                .thenThrow(new ResponseStatusException(
                        HttpStatus.SERVICE_UNAVAILABLE));

        var outcome = f.execution.run(f.request());

        assertEquals("FAILED", outcome.run().status());
        verify(f.sql).param("error", "AI_INFERENCE_FAILED");
    }

    @Test
    void rejectsUnavailableModelProfile() {
        var f = new Fixture();
        when(f.history.findByRequestKey(KEY)).thenReturn(Optional.empty());

        when(f.inference.models()).thenReturn(List.of(
                new FastApiForecastClient.Model(
                        MODEL, true, VERSION, 1800, true)));

        var error = assertThrows(ResponseStatusException.class,
                () -> f.execution.run(f.request()));

        assertEquals(503, error.getStatusCode().value());
        verifyNoInteractions(f.jdbc);
    }

    @Test
    void validatesMissingMalformedAndFutureRequests() {
        var f = new Fixture();

        var invalid = List.of(
                new ForecastExecution.Request(METER, MODEL, TARGET, ""),
                new ForecastExecution.Request(METER, "", TARGET, KEY),
                new ForecastExecution.Request(METER, MODEL, TARGET, "x".repeat(121)),
                new ForecastExecution.Request(
                        METER, MODEL, TARGET.plusSeconds(60), KEY),
                new ForecastExecution.Request(
                        METER, MODEL, Instant.now().plus(7, ChronoUnit.DAYS)
                                .truncatedTo(ChronoUnit.HOURS), KEY)
        );

        var nullError = assertThrows(ResponseStatusException.class,
                () -> f.execution.run(null));
        assertEquals(400, nullError.getStatusCode().value());

        for (var request : invalid) {
            var error = assertThrows(ResponseStatusException.class,
                    () -> f.execution.run(request));
            assertEquals(400, error.getStatusCode().value());
        }

        verifyNoInteractions(f.history, f.jdbc);
    }

    @Test
    void rejectsReusedRequestKeyForDifferentMeter() {
        var f = new Fixture();

        var existing = new ForecastHistory.Run(
                RUN_ID, METER, MODEL, VERSION, TARGET, TARGET,
                START, TARGET, null, "SUCCEEDED",
                new BigDecimal("0.82"), 1L, null, null, null, null);

        when(f.history.findByRequestKey(KEY))
                .thenReturn(Optional.of(existing));

        var conflict = new ForecastExecution.Request(
                UUID.randomUUID(), MODEL, TARGET, KEY);

        var error = assertThrows(ResponseStatusException.class,
                () -> f.execution.run(conflict));

        assertEquals(409, error.getStatusCode().value());
        verifyNoInteractions(f.jdbc);
    }

    @Test
    void requiresBothValidatedLstmModelsForReadiness() {
        var f = new Fixture();

        var lstm = new FastApiForecastClient.Model(
                "lstm-v4", true, "lstm-test", 48, true);
        var attention = new FastApiForecastClient.Model(
                "attention-lstm-v4", true, "attention-test", 48, true);

        assertFalse(f.execution.readyFor(List.of(lstm)));
        assertTrue(f.execution.readyFor(List.of(lstm, attention)));

        var invalid = new FastApiForecastClient.Model(
                "attention-lstm-v4", true, "", 48, true);
        assertFalse(f.execution.readyFor(List.of(lstm, invalid)));
    }
}