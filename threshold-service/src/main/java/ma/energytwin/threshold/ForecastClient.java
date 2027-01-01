package ma.energytwin.threshold;

import java.math.BigDecimal;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import com.fasterxml.jackson.annotation.JsonProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.client.*;
import org.springframework.web.server.ResponseStatusException;

@Component
public class ForecastClient {
    private final RestClient client;
    private final InternalTokenProvider tokens;

    @Autowired
    ForecastClient(@Value("${forecast.url}") String url, InternalTokenProvider tokens) {
        this(ServiceHttp.client(url), tokens);
    }

    ForecastClient(RestClient client) {
        this(client, InternalTokenProvider.noop());
    }

    ForecastClient(RestClient client, InternalTokenProvider tokens) {
        this.client = client;
        this.tokens = tokens;
    }

    record Forecast(UUID id, @JsonProperty("meter_id") UUID meterId, String status,
                    @JsonProperty("issued_at") Instant issuedAt, @JsonProperty("forecast_for") Instant forecastFor,
                    @JsonProperty("model_id") String modelId, @JsonProperty("model_version") String modelVersion,
                    @JsonProperty("predicted_kwh") BigDecimal predictedKwh) {}

    Forecast fetch(UUID id) {
        Forecast f;
        try {
            var request = client.get().uri("/api/v1/forecasts/{id}", id);
            tokens.bearerToken().ifPresent(token -> request.header(HttpHeaders.AUTHORIZATION, "Bearer " + token));
            f = request.retrieve().body(Forecast.class);
        } catch (RestClientResponseException ex) {
            if (ex.getStatusCode().value() == 404)
                throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Forecast not found");
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Forecast Service unavailable", ex);
        } catch (ResourceAccessException ex) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Forecast Service unreachable", ex);
        } catch (RestClientException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Unreadable forecast response", ex);
        }
        if (f == null || !id.equals(f.id()) || f.meterId() == null)
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Invalid forecast identity");
        if (!"SUCCEEDED".equals(f.status()) || f.issuedAt() == null || f.issuedAt().isAfter(Instant.now())
                || f.forecastFor() == null || !f.forecastFor().equals(f.forecastFor().truncatedTo(ChronoUnit.HOURS))
                || invalidText(f.modelId(), 80) || invalidText(f.modelVersion(), 50)
                || f.predictedKwh() == null || f.predictedKwh().signum() < 0 || f.predictedKwh().scale() > 6
                || (long) f.predictedKwh().precision() - f.predictedKwh().scale() > 8)
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_CONTENT, "Forecast cannot be evaluated");
        return f;
    }

    private static boolean invalidText(String value, int limit) {
        return value == null || value.isBlank() || value.length() > limit;
    }
}
