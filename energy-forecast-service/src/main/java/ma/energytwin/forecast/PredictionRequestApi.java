package ma.energytwin.forecast;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonInclude;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import java.util.List;
import java.net.URI;
import org.springframework.beans.factory.annotation.Autowired;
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
    private final MeterAccessClient meterAccess;

    PredictionRequestApi(PredictionRequestService service) {
        this(service, null);
    }

    @Autowired
    PredictionRequestApi(PredictionRequestService service, MeterAccessClient meterAccess) {
        this.service = service;
        this.meterAccess = meterAccess;
    }

    @PostMapping
    public ResponseEntity<Prediction> create(
        @RequestHeader(value = "Idempotency-Key", required = false)
        String key,
        @RequestBody(required = false) Request request
    ) {
        if (request != null && request.meterId() != null
                && ForecastSecurityConfig.isRestrictedUser() && meterAccess != null) {
            meterAccess.requireMeterAccess(request.meterId());
        }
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

    @GetMapping
    public HistoryPage list(
        @RequestParam("meter_id") UUID meterId,
        @RequestParam(name = "page", defaultValue = "0") int page,
        @RequestParam(name = "size", defaultValue = "20") int size
    ) {
        if (ForecastSecurityConfig.isRestrictedUser() && meterAccess != null) {
            meterAccess.requireMeterAccess(meterId);
        }
        return service.list(meterId, page, size);
    }

    record HistoryPage(
        List<HistoryItem> forecasts,
        int page,
        int size,
        @JsonProperty("total_elements") long totalElements,
        @JsonProperty("total_pages") long totalPages
    ) {}

    record HistoryItem(
        @JsonProperty("request_id") UUID requestId,
        String status,
        @JsonProperty("forecast_for") Instant forecastFor,
        boolean historical,
        @JsonProperty("predicted_kwh") BigDecimal predictedKwh,
        @JsonProperty("actual_kwh") BigDecimal actualKwh
    ) {}

    @GetMapping("/{id}")
    public Prediction get(@PathVariable("id") UUID id) {
        var found = service.getWithMeter(id);
        if (ForecastSecurityConfig.isRestrictedUser() && meterAccess != null) {
            meterAccess.requireMeterAccess(found.meterId());
        }
        return found.prediction();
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
