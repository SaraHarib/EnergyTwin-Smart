package ma.energytwin.threshold;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;

class MeterClientTest {
    @Test void verifiesInternalUuidAndMapsMeterFailures() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        MeterClient client = new MeterClient(builder.baseUrl("http://meter.test").build());
        UUID id = UUID.randomUUID();
        server.expect(requestTo("http://meter.test/api/v1/meters/" + id))
            .andRespond(withSuccess("{\"id\":\"" + id + "\"}", org.springframework.http.MediaType.APPLICATION_JSON));
        client.requireMeter(id);
        server.verify();

        server.reset();
        server.expect(requestTo("http://meter.test/api/v1/meters/" + id)).andRespond(withStatus(HttpStatus.NOT_FOUND));
        assertEquals(404, assertThrows(ResponseStatusException.class, () -> client.requireMeter(id)).getStatusCode().value());
        server.verify();

        server.reset();
        server.expect(requestTo("http://meter.test/api/v1/meters/" + id)).andRespond(withServerError());
        assertEquals(503, assertThrows(ResponseStatusException.class, () -> client.requireMeter(id)).getStatusCode().value());
        server.verify();
    }
}
