package ma.energytwin.forecast;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;

@Component
class FastApiForecastClient {
    private final RestClient client;

    FastApiForecastClient(@Value("${AI_BASE_URL:http://localhost:8000}") String baseUrl) {
        var requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(2_000);
        requestFactory.setReadTimeout(10_000);
        client = RestClient.builder()
                .baseUrl(baseUrl)
                .requestFactory(requestFactory)
                .defaultStatusHandler(status -> status.value() == 503, (request, response) -> {
                    throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "AI inference unavailable for this request");
                })
                .defaultStatusHandler(status -> status.isError(), (request, response) -> {
                    throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "AI inference rejected the upstream request");
                })
                .build();
    }

    List<Model> models() {
        try {
            return requireBody(client.get().uri("/v1/models").retrieve()
                    .body(new ParameterizedTypeReference<List<Model>>() {}));
        } catch (ResourceAccessException exception) {
            throw unavailable(exception);
        }
    }

    Prediction predict(String modelId, Instant forecastFor, List<Double> historyKwh) {
        return predict(modelId, forecastFor, historyKwh, null);
    }

    Prediction predict(String modelId, Instant forecastFor, List<Double> historyKwh, Instant trainStartUtc) {
        try {
            return requireBody(client.post().uri("/v1/forecast")
                    .body(new ForecastRequest(modelId, forecastFor.toString(), historyKwh,
                            trainStartUtc == null ? null : trainStartUtc.toString()))
                    .retrieve().body(Prediction.class));
        } catch (ResourceAccessException exception) {
            throw unavailable(exception);
        }
    }

    private static <T> T requireBody(T body) {
        if (body == null) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Empty response from AI inference");
        }
        return body;
    }

    private static ResponseStatusException unavailable(ResourceAccessException cause) {
        return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "AI inference is unreachable", cause);
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    record Model(String id, boolean available, String version, Integer lookback,
                 @JsonProperty("submission_enabled") Boolean submissionEnabled) {
        Model(String id, boolean available) {
            this(id, available, null, null, null);
        }
    }

    private record ForecastRequest(
            @JsonProperty("model_id") String modelId,
            @JsonProperty("forecast_for") String forecastFor,
            @JsonProperty("history_kwh") List<Double> historyKwh,
            @JsonProperty("train_start_utc") String trainStartUtc) {}

    record Prediction(
            @JsonProperty("model_id") String modelId,
            @JsonProperty("model_version") String modelVersion,
            @JsonProperty("forecast_for") Instant forecastFor,
            @JsonProperty("prediction_kwh") Double predictionKwh) {}
}
