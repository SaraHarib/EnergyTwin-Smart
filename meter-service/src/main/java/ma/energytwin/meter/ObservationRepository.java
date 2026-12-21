package ma.energytwin.meter;

import java.time.Instant;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

public interface ObservationRepository extends JpaRepository<Observation, UUID>, JpaSpecificationExecutor<Observation> {
    boolean existsByMeter_IdAndIntervalStartUtc(UUID meterId, Instant intervalStartUtc);
}
