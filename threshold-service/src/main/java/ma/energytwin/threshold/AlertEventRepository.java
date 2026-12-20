package ma.energytwin.threshold;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AlertEventRepository extends JpaRepository<AlertEvent, UUID> {
    List<AlertEvent> findByAlertIdOrderByOccurredAtAsc(UUID alertId);
}
