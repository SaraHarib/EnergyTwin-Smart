package ma.energytwin.threshold;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.server.ResponseStatusException;

@Component
public class MeterClient {
    private final RestClient client;
    private final InternalTokenProvider tokens;

    @Autowired
    public MeterClient(@Value("${meter.url}") String baseUrl, InternalTokenProvider tokens) {
        this(ServiceHttp.client(baseUrl), tokens);
    }

    MeterClient(RestClient client) {
        this(client, InternalTokenProvider.noop());
    }

    MeterClient(RestClient client, InternalTokenProvider tokens) {
        this.client = client;
        this.tokens = tokens;
    }

    public void requireMeter(UUID meterId) {
        try {
            var request = client.get().uri("/api/v1/meters/{id}", meterId);
            tokens.bearerToken().ifPresent(token -> request.header(HttpHeaders.AUTHORIZATION, "Bearer " + token));
            MeterIdentity meter = request.retrieve().body(MeterIdentity.class);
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

    public void requireUserMeterAccess(UUID meterId) {
        String token = ThresholdSecurityConfig.currentBearerToken()
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authentication required"));
        try {
            MeterIdentity meter = client.get().uri("/api/v1/meters/{id}", meterId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .retrieve().body(MeterIdentity.class);
            if (meter == null || !meterId.equals(meter.id())) {
                throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Meter response has an invalid id");
            }
        } catch (RestClientResponseException ex) {
            int code = ex.getStatusCode().value();
            if (code == 403) {
                throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Meter does not belong to the authenticated user", ex);
            }
            if (code == 404) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Meter not found", ex);
            }
            if (code == 401) {
                throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authentication required", ex);
            }
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Meter Service unavailable", ex);
        } catch (RestClientException ex) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Meter Service unavailable", ex);
        }
    }

    public List<UUID> ownedMeterIds() {
        String token = ThresholdSecurityConfig.currentBearerToken()
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authentication required"));
        List<UUID> ids = new ArrayList<>();
        int page = 0;
        int totalPages = 1;
        while (page < totalPages && page < 20) {
            final int currentPage = page;
            MeterPage response;
            try {
                response = client.get()
                    .uri(builder -> builder.path("/api/v1/meters")
                        .queryParam("page", currentPage)
                        .queryParam("size", 200)
                        .build())
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                    .retrieve()
                    .body(MeterPage.class);
            } catch (RestClientResponseException ex) {
                if (ex.getStatusCode().value() == 401) {
                    throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authentication required", ex);
                }
                throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Meter Service unavailable", ex);
            } catch (RestClientException ex) {
                throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Meter Service unavailable", ex);
            }
            if (response == null || response.content() == null) {
                break;
            }
            for (MeterIdentity item : response.content()) {
                if (item != null && item.id() != null) {
                    ids.add(item.id());
                }
            }
            totalPages = response.totalPages() == null ? 0 : response.totalPages();
            page++;
        }
        return List.copyOf(ids);
    }

    private record MeterIdentity(UUID id) {}
    private record MeterPage(List<MeterIdentity> content, Integer totalPages) {}
}
