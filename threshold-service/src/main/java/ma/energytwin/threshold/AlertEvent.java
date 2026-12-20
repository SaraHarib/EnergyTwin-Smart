package ma.energytwin.threshold;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity @Table(name = "alert_events")
public class AlertEvent {
    @Id private UUID id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name = "alert_id", nullable = false, updatable = false)
    private Alert alert;
    @Column(nullable = false, length = 32, updatable = false) private String action;
    @Enumerated(EnumType.STRING) @Column(name = "from_status", length = 18, updatable = false)
    private AlertStatus fromStatus;
    @Enumerated(EnumType.STRING) @Column(name = "to_status", nullable = false, length = 18, updatable = false)
    private AlertStatus toStatus;
    @Column(name = "actor_label", length = 100, updatable = false) private String actorLabel;
    @Column(name = "occurred_at", nullable = false, updatable = false) private Instant occurredAt;

    protected AlertEvent() {}
    public AlertEvent(Alert alert, String action, AlertStatus fromStatus, AlertStatus toStatus, String actorLabel, Instant occurredAt) {
        this.id = UUID.randomUUID(); this.alert = alert; this.action = action;
        this.fromStatus = fromStatus; this.toStatus = toStatus; this.actorLabel = actorLabel;
        this.occurredAt = occurredAt;
    }
    public UUID getId() { return id; }
    public Alert getAlert() { return alert; }
    public String getAction() { return action; }
    public AlertStatus getFromStatus() { return fromStatus; }
    public AlertStatus getToStatus() { return toStatus; }
    public String getActorLabel() { return actorLabel; }
    public Instant getOccurredAt() { return occurredAt; }
}
