package ma.energytwin.forecast;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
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
    private final InternalTokenProvider tokens;

    MeterObservationsClient(String baseUrl) {
        this(baseUrl, InternalTokenProvider.noop());
    }

    @Autowired
    MeterObservationsClient(@Value("${METER_URL:http://meter-service:8081}") String baseUrl,
                            InternalTokenProvider tokens) {
        this.tokens = tokens;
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
            var request = client.get().uri(builder -> builder.path("/api/v1/meters/{id}/observations")
                    .queryParam("from", from.toString()).queryParam("to", forecastFor.toString())
                    .queryParam("page", 0).queryParam("size", lookback + 1).build(meterId));
            tokens.bearerToken().ifPresent(token -> request.header(HttpHeaders.AUTHORIZATION, "Bearer " + token));
            page = request.retrieve().body(ObservationPage.class);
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


    /** Read a fixed 1800-hour training prefix and the 72 hours before target.
     *  Historical data must be real, complete, consecutive observations; never fabricate.
     */
    List<Observation> globalHistory(UUID meterId, Instant forecastFor) {
        final int trainHours = 1800;
        final int latestHours = 72;
        final int pageSize = 200;
        ObservationPage first = globalPage(meterId, forecastFor, 0, pageSize);
        if (first == null || first.totalElements() == null || first.content() == null
                || first.totalElements() < trainHours + latestHours || first.content().size() < latestHours) {
            throw invalidGlobalHistory();
        }
        long total = first.totalElements();
        if (total > 1_000_000L) throw invalidGlobalHistory();
        List<Observation> last = first.content().subList(0, latestHours).stream()
                .sorted(Comparator.comparing(Observation::intervalStartUtc)).toList();
        verifyGlobalHours(last, meterId, forecastFor.minus(latestHours, ChronoUnit.HOURS));

        // Sort order is descending; read the last pages to retrieve the site's
        // earliest 1800 observed hours. No full-history scan on long-lived meters.
        int firstPage = (int) ((total - trainHours) / pageSize);
        int lastPage = (int) ((total - 1) / pageSize);
        List<Observation> early = new ArrayList<>();
        for (int index = firstPage; index <= lastPage; index++) {
            ObservationPage batch = index == 0 ? first : globalPage(meterId, forecastFor, index, pageSize);
            if (batch == null || batch.content() == null || batch.totalElements() == null
                    || batch.totalElements().longValue() != total) {
                throw invalidGlobalHistory();
            }
            early.addAll(batch.content());
        }
        List<Observation> train = early.stream()
                .sorted(Comparator.comparing(Observation::intervalStartUtc))
                .limit(trainHours).toList();
        if (train.size() != trainHours) throw invalidGlobalHistory();
        verifyGlobalHours(train, meterId, train.getFirst().intervalStartUtc());
        if (train.getLast().intervalStartUtc().plus(1, ChronoUnit.HOURS).isAfter(forecastFor)) {
            throw invalidGlobalHistory();
        }
        ArrayList<Observation> result = new ArrayList<>(trainHours + latestHours);
        result.addAll(train);
        result.addAll(last);
        return List.copyOf(result);
    }

    private ObservationPage globalPage(UUID meterId, Instant target, int page, int size) {
        try {
            var request = client.get().uri(builder -> builder.path("/api/v1/meters/{id}/observations")
                    .queryParam("to", target.toString()).queryParam("page", page)
                    .queryParam("size", size).build(meterId));
            tokens.bearerToken().ifPresent(token -> request.header(HttpHeaders.AUTHORIZATION, "Bearer " + token));
            return request.retrieve().body(ObservationPage.class);
        } catch (ResourceAccessException error) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Compteurs indisponibles", error);
        } catch (RestClientException error) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Reponse de mesures invalide", error);
        }
    }

    private static void verifyGlobalHours(List<Observation> observations, UUID meterId, Instant start) {
        for (int index = 0; index < observations.size(); index++) {
            Observation row = observations.get(index);
            if (row == null || row.id() == null || !meterId.equals(row.meterId())
                    || row.intervalStartUtc() == null || row.consumptionKwh() == null
                    || row.consumptionKwh().signum() < 0
                    || !Double.isFinite(row.consumptionKwh().doubleValue())
                    || !start.plus(index, ChronoUnit.HOURS).equals(row.intervalStartUtc())) {
                throw invalidGlobalHistory();
            }
        }
    }

    private static ResponseStatusException invalidGlobalHistory() {
        return new ResponseStatusException(HttpStatus.UNPROCESSABLE_CONTENT,
                "LightGBM global requiert 1800 heures de reference et 72 heures recentes, completes");
    }

    private static ResponseStatusException invalidHistory() {
        return new ResponseStatusException(HttpStatus.UNPROCESSABLE_CONTENT, "A complete and unique hourly history is required");
    }

    private record ObservationPage(List<Observation> content, Long totalElements) {}

    record Observation(UUID id, UUID meterId, Instant intervalStartUtc, BigDecimal consumptionKwh) {}
}
