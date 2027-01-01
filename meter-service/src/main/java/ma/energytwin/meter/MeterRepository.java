package ma.energytwin.meter;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface MeterRepository extends JpaRepository<Meter, UUID> {
    Optional<Meter> findByExternalId(String externalId);
    Page<Meter> findByOwnerSubject(String ownerSubject, Pageable pageable);
}
