package ma.energytwin.forecast;

import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/forecasts")
public class ForecastApi {
    private final FastApiForecastClient inference;
    private final ForecastHistory history;
    private final ForecastExecution execution;
    private final MeterAccessClient meterAccess;

    ForecastApi(FastApiForecastClient inference, ForecastHistory history, ForecastExecution execution) {
        this(inference, history, execution, null);
    }

    @Autowired
    ForecastApi(FastApiForecastClient inference, ForecastHistory history, ForecastExecution execution,
                MeterAccessClient meterAccess) {
        this.inference = inference;
        this.history = history;
        this.execution = execution;
        this.meterAccess = meterAccess;
    }

    @GetMapping
    public ForecastHistory.Page list(@RequestParam(name = "meter_id", required = false) UUID meterId,
                                     @RequestParam(name = "from", required = false) Instant from,
                                     @RequestParam(name = "to", required = false) Instant to,
                                     @RequestParam(name = "page", defaultValue = "0") int page,
                                     @RequestParam(name = "size", defaultValue = "12") int size) {
        if (page < 0 || size < 1 || size > 100) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "page must be nonnegative and size must be between 1 and 100");
        }
        validateRange(from, to);
        if (ForecastSecurityConfig.isRestrictedUser() && meterAccess != null) {
            if (meterId != null) {
                meterAccess.requireMeterAccess(meterId);
            } else {
                return history.listForMeters(meterAccess.ownedMeterIds(), from, to, page, size);
            }
        }
        return history.list(meterId, from, to, page, size);
    }

    @GetMapping("/{id}")
    public ResponseEntity<ForecastHistory.Run> detail(@PathVariable("id") UUID id) {
        var found = history.find(id);
        if (found.isPresent() && ForecastSecurityConfig.isRestrictedUser() && meterAccess != null) {
            meterAccess.requireMeterAccess(found.get().meterId());
        }
        return ResponseEntity.of(found);
    }

    @GetMapping("/compare")
    public List<ForecastHistory.Comparison> compare(@RequestParam(name = "meter_id", required = false) UUID meterId,
                                                    @RequestParam(name = "from", required = false) Instant from,
                                                    @RequestParam(name = "to", required = false) Instant to) {
        validateRange(from, to);
        if (ForecastSecurityConfig.isRestrictedUser() && meterAccess != null) {
            if (meterId != null) {
                meterAccess.requireMeterAccess(meterId);
            } else {
                return history.compareForMeters(meterAccess.ownedMeterIds(), from, to);
            }
        }
        return history.compare(meterId, from, to);
    }

    private static void validateRange(Instant from, Instant to) {
        if (from != null && to != null && !from.isBefore(to)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "from must precede to");
        }
    }

    @GetMapping("/models")
    public List<FastApiForecastClient.Model> models() {
        var models = inference.models();
        if (!execution.readyFor(models)) return models;
        return models.stream().map(model -> new FastApiForecastClient.Model(model.id(), model.available(),
                model.version(), model.lookback(), model.available() && model.lookback() != null)).toList();
    }

    @PostMapping
    public ResponseEntity<?> predict(@RequestBody(required = false) ForecastExecution.Request request) {
        if (!execution.ready()) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(Map.of(
                    "code", "MODEL_NOT_INSTALLED", "message", "Forecast execution is awaiting model validation."));
        }
        var outcome = execution.run(request);
        var run = outcome.run();
        if ("FAILED".equals(run.status())) return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(run);
        if (!outcome.created()) return ResponseEntity.ok(run);
        return ResponseEntity.created(URI.create("/api/v1/forecasts/" + run.id())).body(run);
    }
}
