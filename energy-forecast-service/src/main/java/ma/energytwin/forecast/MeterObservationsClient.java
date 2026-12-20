package ma.energytwin.forecast;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;

@Component
class MeterObservationsClient {
    private final RestClient client;

    MeterObservationsClient(@Value("${METER_URL:http://meter-service:8081}") String baseUrl) {
        var requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(2_000);
        requestFactory.setReadTimeout(8_000);
        client = RestClient.builder().baseUrl(baseUrl).requestFactory(requestFactory)
                .defaultStatusHandler(status -> status.value() == 404, (request, response) -> {
                    throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Meter not found");
                })
                .defaultStatusHandler(status -> status.isError(), (request, response) -> {
                    throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Meter rejected the observations request");
                }).build();
    }

    List<Observation> previousHours(UUID meterId, Instant forecastFor, int lookback) {
        Instant from = forecastFor.minus(lookback, ChronoUnit.HOURS);
        ObservationPage page;
        try {
            page = client.get().uri(builder -> builder.path("/api/v1/meters/{id}/observations")
                    .queryParam("from", from.toString()).queryParam("to", forecastFor.toString())
                    .queryParam("page", 0).queryParam("size", lookback + 1).build(meterId))
                    .retrieve().body(ObservationPage.class);
        } catch (ResourceAccessException error) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Meter is unreachable", error);
        } catch (RestClientException error) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Invalid response from Meter", error);
        }
        if (page == null || page.content() == null || page.totalElements() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Unexpected observation page from Meter");
        }
        if (page.totalElements() != lookback || page.content().size() != lookback) {
            throw invalidHistory();
        }
        for (Observation reading : page.content()) {
            if (reading == null || reading.id() == null || !meterId.equals(reading.meterId())
                    || reading.intervalStartUtc() == null || reading.consumptionKwh() == null
                    || reading.consumptionKwh().signum() < 0 || !Double.isFinite(reading.consumptionKwh().doubleValue())) {
                throw invalidHistory();
            }
        }
        var sorted = page.content().stream().sorted(Comparator.comparing(Observation::intervalStartUtc)).toList();
        for (int index = 0; index < sorted.size(); index++) {
            if (!from.plus(index, ChronoUnit.HOURS).equals(sorted.get(index).intervalStartUtc())) throw invalidHistory();
        }
        return sorted;
    }

    private static ResponseStatusException invalidHistory() {
        return new ResponseStatusException(HttpStatus.UNPROCESSABLE_CONTENT, "A complete and unique hourly history is required");
    }

    private record ObservationPage(List<Observation> content, Long totalElements) {}

    record Observation(UUID id, UUID meterId, Instant intervalStartUtc, BigDecimal consumptionKwh) {}
}
