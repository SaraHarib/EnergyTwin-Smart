package ma.energytwin.threshold;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public final class RuleDto {
    private RuleDto() {}

    public record Create(@JsonProperty("meter_id") UUID meterId,
                         @JsonProperty("threshold_kwh") BigDecimal thresholdKwh, Comparison comparison) {}
    public record Update(@JsonProperty("threshold_kwh") BigDecimal thresholdKwh,
                         Comparison comparison, Boolean active, Long version) {}
    public record Activation(Boolean active, Long version) {}
    public record View(UUID id, @JsonProperty("meter_id") UUID meterId,
                       @JsonProperty("threshold_kwh") BigDecimal thresholdKwh, Comparison comparison,
                       boolean active, long version, @JsonProperty("created_at") Instant createdAt,
                       @JsonProperty("updated_at") Instant updatedAt) {
        public static View from(AlertRule rule) {
            return new View(rule.getId(), rule.getMeterId(), rule.getThresholdKwh(), rule.getComparison(),
                rule.isActive(), rule.getVersion(), rule.getCreatedAt(), rule.getUpdatedAt());
        }
    }
}
