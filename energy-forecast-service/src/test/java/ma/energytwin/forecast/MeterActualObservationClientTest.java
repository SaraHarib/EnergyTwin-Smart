package ma.energytwin.forecast;

import static org.junit.jupiter.api.Assertions.*;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class MeterActualObservationClientTest {
    private static final UUID METER = UUID.fromString("ca48c3f3-dd4f-4ce8-8890-525d3f007a5c");
    private static final Instant HOUR = Instant.parse("2009-12-01T14:00:00Z");
    private static final String PATH = "/api/v1/meters/" + METER + "/observations";
    private HttpServer server;
    private MeterActualObservationClient client;

    @BeforeEach
    void begin() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.start();
        client = new MeterActualObservationClient("http://127.0.0.1:" + server.getAddress().getPort());
    }

    @AfterEach
    void end() { server.stop(0); }

    @Test
    void fetchesOnlyExactTargetHour() {
        var query = new AtomicReference<String>();
        server.createContext(PATH, request -> {
            query.set(request.getRequestURI().getQuery());
            respond(request, """
                    {"content":[{"id":"17abdce1-2e91-49fc-8d1f-4dbc64462c3b",
                    "meterId":"%s","intervalStartUtc":"2009-12-01T14:00:00Z",
                    "consumptionKwh":0.665000}],"totalElements":1}
                    """.formatted(METER));
        });

        var found = client.observationAt(METER, HOUR).orElseThrow();

        assertEquals("from=2009-12-01T14:00:00Z&to=2009-12-01T15:00:00Z&page=0&size=2", query.get());
        assertEquals(0, found.consumptionKwh().compareTo(new java.math.BigDecimal("0.665000")));
    }

    @Test
    void missingHourIsNotAnError() {
        server.createContext(PATH, request -> respond(request, "{\"content\":[],\"totalElements\":0}"));
        assertTrue(client.observationAt(METER, HOUR).isEmpty());
    }

    @Test
    void wrongHourIsRejected() {
        server.createContext(PATH, request -> respond(request, """
                {"content":[{"id":"17abdce1-2e91-49fc-8d1f-4dbc64462c3b",
                "meterId":"%s","intervalStartUtc":"2009-12-01T13:00:00Z",
                "consumptionKwh":0.665000}],"totalElements":1}
                """.formatted(METER)));
        assertThrows(IllegalStateException.class, () -> client.observationAt(METER, HOUR));
    }

    private static void respond(HttpExchange request, String json) throws IOException {
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        request.getResponseHeaders().set("Content-Type", "application/json");
        request.sendResponseHeaders(200, bytes.length);
        try (var body = request.getResponseBody()) { body.write(bytes); }
    }
}
