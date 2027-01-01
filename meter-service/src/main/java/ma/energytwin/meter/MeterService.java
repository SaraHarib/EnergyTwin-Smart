package ma.energytwin.meter;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class MeterService {
    private final MeterRepository meters;
    private final ObservationRepository observations;

    public MeterService(MeterRepository meters, ObservationRepository observations) {
        this.meters = meters;
        this.observations = observations;
    }

    @Transactional
    public Meter createMeter(String externalId, String displayName) {
        return createMeter(externalId, displayName, null);
    }

    @Transactional
    public Meter createMeter(String externalId, String displayName, String ownerSubject) {
        String external = checkedText(externalId, 120, "externalId");
        String name = checkedText(displayName, 200, "displayName");
        String owner = normalizedOwner(ownerSubject);
        if (meters.findByExternalId(external).isPresent()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Meter externalId already exists");
        }
        return meters.saveAndFlush(new Meter(external, name, owner));
    }

    @Transactional
    public Meter assignOwner(UUID id, String ownerSubject) {
        Meter meter = meters.findById(id).orElseThrow(() ->
            new ResponseStatusException(HttpStatus.NOT_FOUND, "Meter not found"));
        meter.assignOwner(normalizedOwner(ownerSubject));
        return meters.saveAndFlush(meter);
    }

    @Transactional(readOnly = true)
    public Page<Meter> listMeters(int page, int size) {
        PageRequest pagination = pageRequest(page, size, "createdAt");
        var restrictedOwner = MeterSecurityConfig.restrictedUserSubject();
        if (restrictedOwner.isPresent()) {
            return meters.findByOwnerSubject(restrictedOwner.get(), pagination);
        }
        return meters.findAll(pagination);
    }

    @Transactional(readOnly = true)
    public Meter getMeter(UUID id) {
        Meter meter = meters.findById(id).orElseThrow(() ->
            new ResponseStatusException(HttpStatus.NOT_FOUND, "Meter not found"));
        var restrictedOwner = MeterSecurityConfig.restrictedUserSubject();
        if (restrictedOwner.isPresent() && !restrictedOwner.get().equals(meter.getOwnerSubject())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Meter does not belong to the authenticated user");
        }
        return meter;
    }

    @Transactional
    public Observation addObservation(UUID meterId, Instant start, BigDecimal kwh, String source) {
        Meter meter = getMeter(meterId);
        checkedObservation(start, kwh);
        String sourceName = checkedText(source, 80, "sourceName");
        if (observations.existsByMeter_IdAndIntervalStartUtc(meterId, start)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Observation already exists for this hour");
        }
        return observations.saveAndFlush(new Observation(meter, start, kwh, sourceName));
    }

    @Transactional(readOnly = true)
    public Observation getObservation(UUID meterId, UUID observationId) {
        getMeter(meterId);
        Observation observation = observations.findById(observationId).orElseThrow(() ->
            new ResponseStatusException(HttpStatus.NOT_FOUND, "Observation not found"));
        if (!observation.getMeter().getId().equals(meterId)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Observation not found for meter");
        }
        return observation;
    }

    @Transactional(readOnly = true)
    public Page<Observation> listObservations(UUID meterId, Instant from, Instant to, int page, int size) {
        getMeter(meterId); // Preserve 404 for unknown meters and 403 for unowned meters even if empty.
        if (from != null && to != null && !from.isBefore(to)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "from must precede to");
        }
        Specification<Observation> condition = (root, query, cb) -> {
            var predicate = cb.equal(root.get("meter").get("id"), meterId);
            if (from != null) {
                predicate = cb.and(predicate, cb.greaterThanOrEqualTo(root.get("intervalStartUtc"), from));
            }
            if (to != null) {
                predicate = cb.and(predicate, cb.lessThan(root.get("intervalStartUtc"), to));
            }
            return predicate;
        };
        return observations.findAll(condition, pageRequest(page, size, "intervalStartUtc"));
    }

    static String normalizedOwner(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String trimmed = value.trim();
        if (trimmed.length() > 128) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                "ownerSubject must have at most 128 characters");
        }
        return trimmed;
    }

    static void checkedObservation(Instant start, BigDecimal kwh) {
        if (start == null || !start.equals(start.truncatedTo(ChronoUnit.HOURS))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "intervalStartUtc must be a UTC hour start");
        }
        if (kwh == null || kwh.signum() < 0 || kwh.scale() > 6 || kwh.precision() - kwh.scale() > 8) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                "consumptionKwh must be nonnegative with at most 8 integer and 6 fractional digits");
        }
    }

    static String checkedText(String value, int max, String field) {
        if (value == null || value.isBlank() || value.trim().length() > max) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                field + " is required and must have at most " + max + " characters");
        }
        return value.trim();
    }

    static PageRequest pageRequest(int page, int size, String orderBy) {
        if (page < 0 || size < 1 || size > 200) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "page >= 0 and 1 <= size <= 200 required");
        }
        return PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, orderBy));
    }
}
