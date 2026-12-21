package ma.energytwin.threshold;

import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import static ma.energytwin.threshold.AlertDto.*;

@RestController
@RequestMapping("/api/v1/alerts")
public class ThresholdApi {
    private final AlertService alerts;
    private final ForecastClient forecasts;

    ThresholdApi(AlertService alerts, ForecastClient forecasts) {
        this.alerts = alerts;
        this.forecasts = forecasts;
    }

    @PostMapping("/evaluate")
    public Evaluation evaluate(@RequestBody Evaluate request) {
        if (request.forecast_id() == null)
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_CONTENT, "forecast_id is required");
        return alerts.evaluate(forecasts.fetch(request.forecast_id()));
    }

    @GetMapping
    public Listing list(@RequestParam(name = "meter_id", required = false) UUID meter,
                        @RequestParam(required = false) AlertStatus status,
                        @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "50") int size) {
        return alerts.list(meter, status, page, size);
    }

    @GetMapping("/{id}")
    public Detail detail(@PathVariable UUID id) { return alerts.detail(id); }

    @PostMapping("/{id}/acknowledge")
    public View acknowledge(@PathVariable UUID id, @RequestBody Actor actor) {
        return alerts.transition(id, AlertStatus.ACKNOWLEDGED, actor.actor_label());
    }

    @PostMapping("/{id}/resolve")
    public View resolve(@PathVariable UUID id, @RequestBody Actor actor) {
        return alerts.transition(id, AlertStatus.RESOLVED, actor.actor_label());
    }
}
