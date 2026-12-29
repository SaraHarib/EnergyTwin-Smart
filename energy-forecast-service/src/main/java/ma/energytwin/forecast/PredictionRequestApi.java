package ma.energytwin.forecast;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonInclude;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import java.net.URI;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;

@RestController
@RequestMapping("/api/v1/forecasts/requests")
@ConditionalOnProperty(
    name = "energytwin.messaging.enabled",
    havingValue = "true"
)
public class PredictionRequestApi {

    private final PredictionRequestService service;

    PredictionRequestApi(PredictionRequestService service) {
        this.service = service;
    }

    @PostMapping
    public ResponseEntity<Prediction> create(
        @RequestHeader(value = "Idempotency-Key", required = false)
        String key,
        @RequestBody(required = false) Request request
    ) {
        Prediction prediction = service.create(key, request);

        return ResponseEntity
            .status(
                "COMPLETED".equals(prediction.status())
                || "FAILED".equals(prediction.status()) ? 200 : 202
            )
            .location(URI.create(
                "/api/v1/forecasts/requests/" + prediction.requestId()
            ))
            .body(prediction);
    }

    @GetMapping("/{id}")
    public Prediction get(@PathVariable("id") UUID id) {
        return service.get(id);
    }

    record Request(
        @JsonProperty("meter_id") UUID meterId,
        @JsonProperty("forecast_for") Instant forecastFor
    ) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    record Prediction(
        @JsonProperty("request_id") UUID requestId,
        String status,
        @JsonProperty("forecast_for") Instant forecastFor,
        boolean historical,
        Result result,
        @JsonProperty("error_code") String errorCode
    ) {}

    record Result(
        @JsonProperty("predicted_kwh") BigDecimal predictedKwh,
        String unit
    ) {}
}