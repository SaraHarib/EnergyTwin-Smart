package ma.energytwin.threshold;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity @Table(name = "alerts", uniqueConstraints = @UniqueConstraint(name = "uq_alert_rule_forecast", columnNames = {"rule_id", "forecast_id"}))
public class Alert {
    @Id private UUID id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name = "rule_id", nullable = false, updatable = false)
    private AlertRule rule;
    @Column(name = "forecast_id", nullable = false, updatable = false) private UUID forecastId;
    @Column(name = "meter_id", nullable = false, updatable = false) private UUID meterId;
    @Column(name = "forecast_for", nullable = false, updatable = false) private Instant forecastFor;
    @Column(name = "model_id", nullable = false, length = 80, updatable = false) private String modelId;
    @Column(name = "model_version", nullable = false, length = 50, updatable = false) private String modelVersion;
    @Column(name = "predicted_kwh", nullable = false, precision = 14, scale = 6, updatable = false) private BigDecimal predictedKwh;
    @Column(name = "threshold_snapshot_kwh", nullable = false, precision = 14, scale = 6, updatable = false)
    private BigDecimal thresholdSnapshotKwh;
    @Enumerated(EnumType.STRING) @Column(name = "comparison_snapshot", nullable = false, length = 8, updatable = false)
    private Comparison comparisonSnapshot;
    @Column(name = "rule_version", nullable = false, updatable = false) private long ruleVersion;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 18) private AlertStatus status;
    @Column(name = "detected_at", nullable = false, updatable = false) private Instant detectedAt;
    @Column(name = "acknowledged_at") private Instant acknowledgedAt;
    @Column(name = "resolved_at") private Instant resolvedAt;

    protected Alert() {}
    public Alert(AlertRule rule, UUID forecastId, Instant forecastFor, String modelId,
                 String modelVersion, BigDecimal predictedKwh) {
        this(rule, forecastId, forecastFor, modelId, modelVersion, predictedKwh, Instant.now());
    }
    Alert(AlertRule rule, UUID forecastId, Instant forecastFor, String modelId,
          String modelVersion, BigDecimal predictedKwh, Instant detectedAt) {
        this.id = UUID.randomUUID(); this.rule = rule; this.forecastId = forecastId;
        this.meterId = rule.getMeterId(); this.forecastFor = forecastFor;
        this.modelId = modelId; this.modelVersion = modelVersion; this.predictedKwh = predictedKwh;
        this.thresholdSnapshotKwh = rule.getThresholdKwh(); this.comparisonSnapshot = rule.getComparison();
        this.ruleVersion = rule.getVersion(); this.status = AlertStatus.OPEN; this.detectedAt = detectedAt;
    }
    public UUID getId() { return id; }
    public AlertRule getRule() { return rule; }
    public UUID getForecastId() { return forecastId; }
    public UUID getMeterId() { return meterId; }
    public Instant getForecastFor() { return forecastFor; }
    public String getModelId() { return modelId; }
    public String getModelVersion() { return modelVersion; }
    public BigDecimal getPredictedKwh() { return predictedKwh; }
    public BigDecimal getThresholdSnapshotKwh() { return thresholdSnapshotKwh; }
    public Comparison getComparisonSnapshot() { return comparisonSnapshot; }
    public long getRuleVersion() { return ruleVersion; }
    public AlertStatus getStatus() { return status; }
    public Instant getDetectedAt() { return detectedAt; }
    public Instant getAcknowledgedAt() { return acknowledgedAt; }
    public Instant getResolvedAt() { return resolvedAt; }
    public void acknowledge(Instant at) { this.status = AlertStatus.ACKNOWLEDGED; this.acknowledgedAt = at; }
    public void resolve(Instant at) { this.status = AlertStatus.RESOLVED; this.resolvedAt = at; }
}
