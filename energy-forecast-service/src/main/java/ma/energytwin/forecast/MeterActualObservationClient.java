package ma.energytwin.forecast;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/** Reads the *target* hour from Meter. It is separate from the input lookback. */
@Component
class MeterActualObservationClient {
    private final RestClient client;
    private final InternalTokenProvider tokens;

    MeterActualObservationClient(String baseUrl) {
        this(baseUrl, InternalTokenProvider.noop());
    }

    @Autowired
    MeterActualObservationClient(@Value("${METER_URL:http://meter-service:8081}") String baseUrl,
                                 InternalTokenProvider tokens) {
        this.tokens = tokens;
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(2_000);
        factory.setReadTimeout(5_000);
        client = RestClient.builder().baseUrl(baseUrl).requestFactory(factory).build();
    }

    Optional<Actual> observationAt(UUID meterId, Instant hour) {
        if (meterId == null || hour == null || !hour.equals(hour.truncatedTo(ChronoUnit.HOURS))) {
            throw new IllegalArgumentException("Expected a meter and an exact UTC target hour");
        }
        ObservationPage page;
        try {
            var request = client.get().uri(builder -> builder.path("/api/v1/meters/{id}/observations")
                    .queryParam("from", hour.toString())
                    .queryParam("to", hour.plus(1, ChronoUnit.HOURS).toString())
                    .queryParam("page", 0).queryParam("size", 2).build(meterId));
            tokens.bearerToken().ifPresent(token -> request.header(HttpHeaders.AUTHORIZATION, "Bearer " + token));
            page = request.retrieve().body(ObservationPage.class);
        } catch (RestClientException error) {
            throw new IllegalStateException("Cannot fetch the target-hour observation from Meter", error);
        }
        if (page == null || page.content() == null || page.totalElements() == null) {
            throw new IllegalStateException("Meter returned an incomplete observation page");
        }
        if (page.totalElements() == 0 && page.content().isEmpty()) {
            return Optional.empty(); // Observation has not arrived; retry on a later schedule.
        }
        if (page.totalElements() != 1 || page.content().size() != 1) {
            throw new IllegalStateException("Expected one unique target-hour observation");
        }
        Actual actual = page.content().getFirst();
        if (actual == null || actual.id() == null || !meterId.equals(actual.meterId())
                || !hour.equals(actual.intervalStartUtc()) || actual.consumptionKwh() == null
                || actual.consumptionKwh().signum() < 0 || actual.consumptionKwh().scale() > 6
                || actual.consumptionKwh().precision() - actual.consumptionKwh().scale() > 8) {
            throw new IllegalStateException("Meter returned an invalid target-hour observation");
        }
        return Optional.of(actual);
    }

    record Actual(UUID id, UUID meterId, Instant intervalStartUtc, BigDecimal consumptionKwh) {}
    private record ObservationPage(List<Actual> content, Long totalElements) {}
}
