package ma.energytwin.threshold;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AlertRepository extends JpaRepository<Alert, UUID>,
        org.springframework.data.jpa.repository.JpaSpecificationExecutor<Alert> {
    java.util.List<Alert> findByForecastIdOrderByIdAsc(UUID forecastId);

    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @org.springframework.data.jpa.repository.Query("select a from Alert a where a.id = :id")
    Optional<Alert> lockById(UUID id);
    Optional<Alert> findByRuleIdAndForecastId(UUID ruleId, UUID forecastId);
}
