package ma.energytwin.threshold;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity @Table(name = "alert_rules")
public class AlertRule {
    @Id private UUID id;
    @Column(name = "meter_id", nullable = false) private UUID meterId;
    @Column(name = "threshold_kwh", nullable = false, precision = 14, scale = 6) private BigDecimal thresholdKwh;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 8) private Comparison comparison;
    @Column(nullable = false) private boolean active;
    @Version @Column(nullable = false) private long version;
    @Column(name = "created_at", nullable = false, updatable = false) private Instant createdAt;
    @Column(name = "updated_at", nullable = false) private Instant updatedAt;

    protected AlertRule() {}
    public AlertRule(UUID meterId, BigDecimal thresholdKwh, Comparison comparison) {
        this.id = UUID.randomUUID(); this.meterId = meterId; this.thresholdKwh = thresholdKwh;
        this.comparison = comparison; this.active = true; this.version = 1;
        this.createdAt = Instant.now(); this.updatedAt = createdAt;
    }
    public UUID getId() { return id; }
    public UUID getMeterId() { return meterId; }
    public BigDecimal getThresholdKwh() { return thresholdKwh; }
    public Comparison getComparison() { return comparison; }
    public boolean isActive() { return active; }
    public long getVersion() { return version; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public void revise(BigDecimal thresholdKwh, Comparison comparison, boolean active) {
        this.thresholdKwh = thresholdKwh; this.comparison = comparison; this.active = active;
        this.updatedAt = Instant.now();
    }
}
