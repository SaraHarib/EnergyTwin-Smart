package ma.energytwin.forecast;

import static org.junit.jupiter.api.Assertions.*;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

class GlobalMeterObservationsClientTest {
    private static final UUID METER =
            UUID.fromString("6d7b6ba8-5c2b-449e-999f-71d5a6c44f68");
    private static final Instant TARGET =
            Instant.parse("2026-12-20T11:00:00Z");

    private HttpServer server;
    private MeterObservationsClient client;

    @BeforeEach
    void setup() throws Exception {
        server = HttpServer.create(
                new InetSocketAddress("127.0.0.1", 0), 0);
        server.start();
        client = new MeterObservationsClient(
                "http://127.0.0.1:" + server.getAddress().getPort());
    }

    @AfterEach
    void cleanup() {
        server.stop(0);
    }

    @Test
    void loadsCompleteTrainingAndRecentHistory() {
        serveHistory(1872, -1);

        var observations = client.globalHistory(METER, TARGET);

        assertEquals(1872, observations.size());
        assertEquals(TARGET.minus(1872, ChronoUnit.HOURS),
                observations.getFirst().intervalStartUtc());
        assertEquals(TARGET.minus(1, ChronoUnit.HOURS),
                observations.getLast().intervalStartUtc());
        assertEquals(METER, observations.getFirst().meterId());
    }

    @Test
    void rejectsInsufficientHistory() {
        serveHistory(1871, -1);
        assertRejected();
    }

    @Test
    void rejectsDiscontinuousTrainingHistory() {
        serveHistory(1872, 100);
        assertRejected();
    }

    @Test
    void rejectsDiscontinuousRecentHistory() {
        serveHistory(1872, 1850);
        assertRejected();
    }

    @Test
    void rejectsExcessiveObservationCount() {
        serveHistory(1_000_001, -1);
        assertRejected();
    }

    private void assertRejected() {
        var error = assertThrows(ResponseStatusException.class,
                () -> client.globalHistory(METER, TARGET));
        assertEquals(422, error.getStatusCode().value());
    }

    private void serveHistory(int count, int shiftedIndex) {
        String path = "/api/v1/meters/" + METER + "/observations";

        server.createContext(path, exchange -> {
            String query = exchange.getRequestURI().getRawQuery();
            int page = queryNumber(query, "page");
            int size = queryNumber(query, "size");
            int start = page * size;
            int end = Math.min(count, start + size);

            StringBuilder json = new StringBuilder("{\"content\":[");

            for (int offset = start; offset < end; offset++) {
                if (offset > start) json.append(',');

                int index = count - 1 - offset;
                Instant hour = TARGET.minus(
                        count - index, ChronoUnit.HOURS);

                if (index == shiftedIndex) {
                    hour = hour.plus(2, ChronoUnit.HOURS);
                }

                UUID id = UUID.nameUUIDFromBytes(
                        ("observation-" + index).getBytes(
                                StandardCharsets.UTF_8));

                json.append("{\"id\":\"").append(id)
                    .append("\",\"meterId\":\"").append(METER)
                    .append("\",\"intervalStartUtc\":\"").append(hour)
                    .append("\",\"consumptionKwh\":0.75}");
            }

            json.append("],\"totalElements\":")
                .append(count).append('}');

            byte[] bytes = json.toString().getBytes(
                    StandardCharsets.UTF_8);

            exchange.getResponseHeaders().set(
                    "Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);

            try (var body = exchange.getResponseBody()) {
                body.write(bytes);
            }
        });
    }

    private static int queryNumber(String query, String key) {
        for (String parameter : query.split("&")) {
            String[] parts = parameter.split("=", 2);
            if (parts.length == 2 && parts[0].equals(key)) {
                return Integer.parseInt(parts[1]);
            }
        }
        throw new IllegalArgumentException("Missing parameter: " + key);
    }
}