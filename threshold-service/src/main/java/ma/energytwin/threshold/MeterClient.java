package ma.energytwin.threshold;

import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.server.ResponseStatusException;

@Component
public class MeterClient {
    private final RestClient client;

    @Autowired
    public MeterClient(@Value("${meter.url}") String baseUrl) {
        this(ServiceHttp.client(baseUrl));
    }

    MeterClient(RestClient client) { this.client = client; }

    public void requireMeter(UUID meterId) {
        try {
            MeterIdentity meter = client.get().uri("/api/v1/meters/{id}", meterId)
                .retrieve().body(MeterIdentity.class);
            if (meter == null || !meterId.equals(meter.id())) {
                throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Meter response has an invalid id");
            }
        } catch (RestClientResponseException ex) {
            if (ex.getStatusCode().value() == 404) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Meter not found", ex);
            }
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Meter Service unavailable", ex);
        } catch (RestClientException ex) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Meter Service unavailable", ex);
        }
    }

    private record MeterIdentity(UUID id) {}
}
