package ma.energytwin.threshold;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

final class AlertDto {
    record Evaluate(UUID forecast_id) {}
    record Actor(String actor_label) {}
    enum Timing { ANTICIPATED, RETROSPECTIVE }
    enum Outcome { CREATED, ALREADY_EXISTS, NO_THRESHOLD_EXCEEDED, NO_ACTIVE_RULES }
    record Evaluation(UUID forecast_id, Instant evaluated_at, Timing timing, int evaluated_rules,
                      Outcome outcome, List<UUID> created_alert_ids, List<UUID> already_existing_alert_ids) {}
    record View(UUID id, UUID rule_id, long rule_version, UUID forecast_id, UUID meter_id, Instant forecast_for,
                String model_id, String model_version, BigDecimal predicted_kwh, BigDecimal threshold_snapshot_kwh,
                Comparison comparison_snapshot, AlertStatus status, Instant detected_at, Timing timing,
                Instant acknowledged_at, Instant resolved_at) {
        static View of(Alert a) {
            return new View(a.getId(), a.getRule().getId(), a.getRuleVersion(), a.getForecastId(), a.getMeterId(),
                    a.getForecastFor(), a.getModelId(), a.getModelVersion(), a.getPredictedKwh(),
                    a.getThresholdSnapshotKwh(), a.getComparisonSnapshot(), a.getStatus(), a.getDetectedAt(),
                    timingAt(a.getDetectedAt(), a.getForecastFor()), a.getAcknowledgedAt(), a.getResolvedAt());
        }
    }
    record Event(UUID id, String action, AlertStatus from_status, AlertStatus to_status, String actor_label, Instant occurred_at) {
        static Event of(AlertEvent e) {
            return new Event(e.getId(), e.getAction(), e.getFromStatus(), e.getToStatus(), e.getActorLabel(), e.getOccurredAt());
        }
    }
    record Detail(View alert, List<Event> history) {}
    record Listing(List<View> content, int page, int size, long total_elements, int total_pages) {}
    static Timing timingAt(Instant at, Instant target) {
        return at.isBefore(target) ? Timing.ANTICIPATED : Timing.RETROSPECTIVE;
    }
}
