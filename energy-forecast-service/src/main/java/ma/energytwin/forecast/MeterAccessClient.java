package ma.energytwin.forecast;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.server.ResponseStatusException;

/** Verifies meter ownership against meter-service using the authenticated user's Bearer JWT. */
@Component
class MeterAccessClient {
    private final RestClient client;

    @Autowired
    MeterAccessClient(@Value("${METER_URL:http://meter-service:8081}") String baseUrl) {
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(2_000);
        factory.setReadTimeout(5_000);
        this.client = RestClient.builder().baseUrl(baseUrl).requestFactory(factory).build();
    }

    MeterAccessClient(RestClient client) {
        this.client = client;
    }

    void requireMeterAccess(UUID meterId) {
        String token = ForecastSecurityConfig.currentBearerToken()
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authentication required"));
        try {
            client.get()
                .uri("/api/v1/meters/{id}", meterId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .retrieve()
                .toBodilessEntity();
        } catch (RestClientResponseException ex) {
            int code = ex.getStatusCode().value();
            if (code == 403) {
                throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Meter does not belong to the authenticated user");
            }
            if (code == 404) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Meter not found");
            }
            if (code == 401) {
                throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authentication required");
            }
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Meter service unavailable", ex);
        } catch (RestClientException ex) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Meter service unreachable", ex);
        }
    }

    List<UUID> ownedMeterIds() {
        String token = ForecastSecurityConfig.currentBearerToken()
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
                    throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authentication required");
                }
                throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Meter service unavailable", ex);
            } catch (RestClientException ex) {
                throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Meter service unreachable", ex);
            }
            if (response == null || response.content() == null) {
                break;
            }
            for (MeterSummary item : response.content()) {
                if (item != null && item.id() != null) {
                    ids.add(item.id());
                }
            }
            totalPages = response.totalPages() == null ? 0 : response.totalPages();
            page++;
        }
        return List.copyOf(ids);
    }

    private record MeterSummary(UUID id) {}
    private record MeterPage(List<MeterSummary> content, Integer totalPages) {}
}
