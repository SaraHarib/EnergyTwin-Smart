package ma.energytwin.forecast;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;

import com.jayway.jsonpath.JsonPath;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

class FastApiForecastClientTest {
    private HttpServer server;
    private FastApiForecastClient client;

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.start();
        client = new FastApiForecastClient("http://127.0.0.1:" + server.getAddress().getPort());
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    @Test
    void sendsHourlyHistoryAndReadsPersistencePrediction() {
        var method = new AtomicReference<String>();
        var requestBody = new AtomicReference<String>();
        server.createContext("/v1/forecast", exchange -> {
            method.set(exchange.getRequestMethod());
            requestBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            respond(exchange, 200, """
                    {"model_id":"persistence-v1","model_version":"1.0.0",
                     "forecast_for":"2026-12-20T16:00:00+00:00","prediction_kwh":0.82}
                    """);
        });
        Instant target = Instant.parse("2026-12-20T16:00:00Z");

        var prediction = client.predict("persistence-v1", target, List.of(0.75, 0.82));

        var request = JsonPath.parse(requestBody.get());
        assertEquals("POST", method.get());
        assertEquals("persistence-v1", request.read("$.model_id", String.class));
        assertEquals(target.toString(), request.read("$.forecast_for", String.class));
        assertEquals(List.of(0.75, 0.82), request.read("$.history_kwh", List.class));
        assertEquals("persistence-v1", prediction.modelId());
        assertEquals("1.0.0", prediction.modelVersion());
        assertEquals(target, prediction.forecastFor());
        assertEquals(0.82, prediction.predictionKwh().doubleValue());
    }

    @Test
    void forecastApiUsesAvailabilityFromFastApi() {
        server.createContext("/v1/models", exchange -> respond(exchange, 200, """
                [{"id":"persistence-v1","available":true},{"id":"lstm-v4","available":false}]
                """));

        assertEquals(List.of(new FastApiForecastClient.Model("persistence-v1", true),
                        new FastApiForecastClient.Model("lstm-v4", false)),
                new ForecastApi(client, mock(ForecastHistory.class), mock(ForecastExecution.class)).models());
    }

    @Test
    void unavailableModelKeepsServiceUnavailableStatus() {
        server.createContext("/v1/forecast", exchange -> respond(exchange, 503, """
                {"detail":{"code":"MODEL_NOT_INSTALLED"}}
                """));

        var error = assertThrows(ResponseStatusException.class, () -> client.predict(
                "lstm-v4", Instant.parse("2026-12-20T16:00:00Z"), List.of(0.75, 0.82)));

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, error.getStatusCode());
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
