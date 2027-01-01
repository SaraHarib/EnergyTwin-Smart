package ma.energytwin.threshold;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;
import org.springframework.data.domain.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import static ma.energytwin.threshold.AlertDto.*;

@Service
class AlertService {
    private final AlertRuleRepository rules;
    private final AlertRepository alerts;
    private final AlertEventRepository events;

    AlertService(AlertRuleRepository rules, AlertRepository alerts, AlertEventRepository events) {
        this.rules = rules;
        this.alerts = alerts;
        this.events = events;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Evaluation evaluate(ForecastClient.Forecast forecast) {
        // Serialize evaluations and rule edits on the same rule rows. Read prior alerts
        // after acquiring locks so a waiting transaction sees its predecessor's commit.
        var active = rules.findByMeterIdAndActiveTrueOrderByIdAsc(forecast.meterId());
        var previous = alerts.findByForecastIdOrderByIdAsc(forecast.id());
        Set<UUID> seen = new HashSet<>();
        for (Alert a : previous) seen.add(a.getRule().getId());
        var existing = previous.stream().map(Alert::getId).toList();
        List<UUID> created = new ArrayList<>();
        Instant at = Instant.now().truncatedTo(ChronoUnit.MICROS);
        for (AlertRule rule : active) {
            if (seen.contains(rule.getId())) continue;
            int cmp = forecast.predictedKwh().compareTo(rule.getThresholdKwh());
            if (cmp > 0 || (cmp == 0 && rule.getComparison() == Comparison.GTE)) {
                var alert = new Alert(rule, forecast.id(), forecast.forecastFor(), forecast.modelId(),
                        forecast.modelVersion(), forecast.predictedKwh(), at);
                created.add(alerts.save(alert).getId());
            }
        }
        Outcome outcome;
        if (!created.isEmpty()) outcome = Outcome.CREATED;
        else if (!existing.isEmpty()) outcome = Outcome.ALREADY_EXISTS;
        else if (active.isEmpty()) outcome = Outcome.NO_ACTIVE_RULES;
        else outcome = Outcome.NO_THRESHOLD_EXCEEDED;
        return new Evaluation(forecast.id(), at, timingAt(at, forecast.forecastFor()), active.size(),
                outcome, created, existing);
    }

    @Transactional(readOnly = true)
    public Listing list(UUID meter, AlertStatus status, int page, int size) {
        if (page < 0 || size < 1 || size > 200)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid pagination");
        var pagination = PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "detectedAt", "id"));
        var result = alerts.findAll((root, query, cb) -> {
            var predicate = cb.conjunction();
            if (meter != null) predicate = cb.and(predicate, cb.equal(root.get("meterId"), meter));
            if (status != null) predicate = cb.and(predicate, cb.equal(root.get("status"), status));
            return predicate;
        }, pagination);
        return new Listing(result.map(View::of).getContent(), page, size, result.getTotalElements(), result.getTotalPages());
    }

    @Transactional(readOnly = true)
    public Listing listForMeters(List<UUID> meters, AlertStatus status, int page, int size) {
        if (page < 0 || size < 1 || size > 200)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid pagination");
        if (meters == null || meters.isEmpty()) {
            return new Listing(List.of(), page, size, 0, 0);
        }
        var pagination = PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "detectedAt", "id"));
        var result = alerts.findAll((root, query, cb) -> {
            var predicate = root.get("meterId").in(meters);
            if (status != null) predicate = cb.and(predicate, cb.equal(root.get("status"), status));
            return predicate;
        }, pagination);
        return new Listing(result.map(View::of).getContent(), page, size, result.getTotalElements(), result.getTotalPages());
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Detail detail(UUID id) {
        Alert alert = alerts.findById(id).orElseThrow(AlertService::missing);
        return new Detail(View.of(alert), events.findByAlertIdOrderByOccurredAtAsc(id).stream().map(Event::of).toList());
    }

    @Transactional
    public View transition(UUID id, AlertStatus target, String actor) {
        if (actor == null || actor.isBlank() || actor.trim().length() > 100)
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_CONTENT, "actor_label must contain 1 to 100 characters");
        Alert alert = alerts.lockById(id).orElseThrow(AlertService::missing);
        AlertStatus from = alert.getStatus();
        Instant at = Instant.now().truncatedTo(ChronoUnit.MICROS);
        if (from == AlertStatus.OPEN && target == AlertStatus.ACKNOWLEDGED)
            alert.acknowledge(at);
        else if (from == AlertStatus.ACKNOWLEDGED && target == AlertStatus.RESOLVED)
            alert.resolve(at);
        else throw new ResponseStatusException(HttpStatus.CONFLICT, "Transition forbidden from " + from + " to " + target);
        events.save(new AlertEvent(alert, target.name(), from, target, actor.trim(), at));
        return View.of(alert);
    }

    private static ResponseStatusException missing() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "Alert not found");
    }
}
