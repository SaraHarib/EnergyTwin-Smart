package ma.energytwin.threshold;

import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import static ma.energytwin.threshold.AlertDto.*;

@RestController
@RequestMapping("/api/v1/alerts")
public class ThresholdApi {
    private final AlertService alerts;
    private final ForecastClient forecasts;
    private final MeterClient meters;

    ThresholdApi(AlertService alerts, ForecastClient forecasts) {
        this(alerts, forecasts, null);
    }

    @Autowired
    ThresholdApi(AlertService alerts, ForecastClient forecasts, MeterClient meters) {
        this.alerts = alerts;
        this.forecasts = forecasts;
        this.meters = meters;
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
        if (ThresholdSecurityConfig.isRestrictedUser() && meters != null) {
            if (meter != null) {
                meters.requireUserMeterAccess(meter);
            } else {
                return alerts.listForMeters(meters.ownedMeterIds(), status, page, size);
            }
        }
        return alerts.list(meter, status, page, size);
    }

    @GetMapping("/{id}")
    public Detail detail(@PathVariable UUID id) {
        Detail detail = alerts.detail(id);
        if (ThresholdSecurityConfig.isRestrictedUser() && meters != null) {
            meters.requireUserMeterAccess(detail.alert().meter_id());
        }
        return detail;
    }

    @PostMapping("/{id}/acknowledge")
    public View acknowledge(@PathVariable UUID id, @RequestBody Actor actor) {
        return alerts.transition(id, AlertStatus.ACKNOWLEDGED, actor.actor_label());
    }

    @PostMapping("/{id}/resolve")
    public View resolve(@PathVariable UUID id, @RequestBody Actor actor) {
        return alerts.transition(id, AlertStatus.RESOLVED, actor.actor_label());
    }
}
