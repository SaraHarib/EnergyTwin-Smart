package ma.energytwin.threshold;

import java.util.Collection;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AlertRuleRepository extends JpaRepository<AlertRule, UUID> {
    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    java.util.List<AlertRule> findByMeterIdAndActiveTrueOrderByIdAsc(UUID meterId);
    Page<AlertRule> findByMeterId(UUID meterId, Pageable pageable);
    Page<AlertRule> findByMeterIdIn(Collection<UUID> meterIds, Pageable pageable);
}
