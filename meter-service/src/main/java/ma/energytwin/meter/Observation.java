package ma.energytwin.meter;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "observations")
public class Observation {
    @Id
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "meter_id", nullable = false)
    private Meter meter;

    @Column(name = "interval_start_utc", nullable = false)
    private Instant intervalStartUtc;

    @Column(name = "consumption_kwh", nullable = false, precision = 14, scale = 6)
    private BigDecimal consumptionKwh;

    @Column(name = "source_name", nullable = false, length = 80)
    private String sourceName;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected Observation() {}

    public Observation(Meter meter, Instant intervalStartUtc, BigDecimal consumptionKwh, String sourceName) {
        this.id = UUID.randomUUID();
        this.meter = meter;
        this.intervalStartUtc = intervalStartUtc;
        this.consumptionKwh = consumptionKwh;
        this.sourceName = sourceName;
        this.createdAt = Instant.now();
    }

    public UUID getId() { return id; }
    public Meter getMeter() { return meter; }
    public Instant getIntervalStartUtc() { return intervalStartUtc; }
    public BigDecimal getConsumptionKwh() { return consumptionKwh; }
    public String getSourceName() { return sourceName; }
    public Instant getCreatedAt() { return createdAt; }
}
