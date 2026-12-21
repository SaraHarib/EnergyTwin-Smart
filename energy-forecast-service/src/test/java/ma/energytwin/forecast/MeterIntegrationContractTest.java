package ma.energytwin.forecast;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.RETURNS_SELF;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.server.ResponseStatusException;

class MeterIntegrationContractTest {
    private static final UUID METER = UUID.fromString("6d7b6ba8-5c2b-449e-999f-71d5a6c44f68");
    private static final Instant TARGET = Instant.parse("2026-12-20T11:00:00Z");
    private static final String PATH = "/api/v1/meters/" + METER + "/observations";
    private HttpServer server;
    private MeterObservationsClient meters;

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.start();
        meters = new MeterObservationsClient("http://127.0.0.1:" + server.getAddress().getPort());
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    @Test
    void readsTheKnownObservationUsingAnExclusiveUpperBound() {
        var query = new AtomicReference<String>();
        server.createContext(PATH, exchange -> {
            query.set(exchange.getRequestURI().getQuery());
            respond(exchange, 200, """
                    {"content":[{"id":"11111111-2222-4333-8444-555555555555","meterId":"%s",
                    "intervalStartUtc":"2026-12-20T10:00:00Z","consumptionKwh":0.8}],"totalElements":1}
                    """.formatted(METER));
        });

        var observation = meters.previousHours(METER, TARGET, 1).getFirst();

        assertEquals("from=2026-12-20T10:00:00Z&to=2026-12-20T11:00:00Z&page=0&size=2", query.get());
        assertEquals(new BigDecimal("0.8"), observation.consumptionKwh());
        assertEquals(Instant.parse("2026-12-20T10:00:00Z"), observation.intervalStartUtc());
    }

    @Test
    void missingMeasurementsReturn422() {
        server.createContext(PATH, exchange -> respond(exchange, 200, "{\"content\":[],\"totalElements\":0}"));
        var error = assertThrows(ResponseStatusException.class, () -> meters.previousHours(METER, TARGET, 1));
        assertEquals(422, error.getStatusCode().value());
    }

    @Test
    void missingMeterReturns404() {
        server.createContext(PATH, exchange -> respond(exchange, 404, "{}"));
        var error = assertThrows(ResponseStatusException.class, () -> meters.previousHours(METER, TARGET, 1));
        assertEquals(HttpStatus.NOT_FOUND, error.getStatusCode());
    }

    @Test
    void readinessStaysClosedWithTheCurrentModelCatalog() {
        var inference = mock(FastApiForecastClient.class);
        var history = mock(ForecastHistory.class);
        var jdbc = mock(JdbcClient.class);
        when(inference.models()).thenReturn(List.of(new FastApiForecastClient.Model("persistence-v1", true),
                new FastApiForecastClient.Model("lstm-v4", false),
                new FastApiForecastClient.Model("attention-lstm-v4", false)));

        assertFalse(new ForecastExecution(inference, meters, history, jdbc, true).ready());
        verifyNoInteractions(history, jdbc);
    }

    @Test
    void baselineArchivesTheMeasuredValueAndReusesTheSameRecord() {
        var inference = mock(FastApiForecastClient.class);
        var meterClient = mock(MeterObservationsClient.class);
        var history = mock(ForecastHistory.class);
        var jdbc = mock(JdbcClient.class);
        var sql = mock(JdbcClient.StatementSpec.class, RETURNS_SELF);
        @SuppressWarnings("unchecked") var query = (JdbcClient.MappedQuerySpec<UUID>) mock(JdbcClient.MappedQuerySpec.class);
        var runId = UUID.fromString("aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee");
        var observationId = UUID.fromString("11111111-2222-4333-8444-555555555555");
        var start = Instant.parse("2026-12-20T10:00:00Z");
        var kwh = new BigDecimal("0.8");
        var archived = new ForecastHistory.Run(runId, METER, "persistence-v1", "1.0.0", TARGET, TARGET,
                start, TARGET, null, "SUCCEEDED", kwh, 1L, null, null, null, null);
        when(meterClient.previousHours(METER, TARGET, 1)).thenReturn(List.of(new MeterObservationsClient.Observation(observationId, METER, start, kwh)));
        when(inference.predict("persistence-v1", TARGET, List.of(0.8)))
                .thenReturn(new FastApiForecastClient.Prediction("persistence-v1", "1.0.0", TARGET, 0.8));
        when(jdbc.sql(anyString())).thenReturn(sql);
        when(sql.query(UUID.class)).thenReturn(query);
        when(query.optional()).thenReturn(Optional.of(runId));
        when(history.find(runId)).thenReturn(Optional.of(archived));
        when(history.findByRequestKey("contract-check")).thenReturn(Optional.empty(), Optional.of(archived));
        var execution = new ForecastExecution(inference, meterClient, history, jdbc, true);
        var request = new ForecastExecution.Request(METER, "persistence-v1", TARGET, "contract-check");

        assertEquals(new ForecastExecution.Outcome(archived, true), execution.run(request));
        assertEquals(new ForecastExecution.Outcome(archived, false), execution.run(request));
        verify(inference).predict("persistence-v1", TARGET, List.of(0.8));
        verify(sql).param("prediction", kwh);
        verify(sql).param("status", "SUCCEEDED");
    }

    private static void respond(HttpExchange exchange, int status, String json) throws IOException {
        byte[] body = json.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, body.length);
        try (var output = exchange.getResponseBody()) {
            output.write(body);
        }
    }
}
