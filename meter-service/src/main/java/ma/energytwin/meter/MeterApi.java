package ma.energytwin.meter;

import java.math.BigDecimal;
import java.net.URI;
import java.time.Instant;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/meters")
public class MeterApi {
    private final MeterService service;

    public MeterApi(MeterService service) { this.service = service; }

    public record MeterRequest(String externalId, String displayName) {}
    public record ObservationRequest(Instant intervalStartUtc, BigDecimal consumptionKwh, String sourceName) {}
    public record MeterView(UUID id, String externalId, String displayName, Instant createdAt) {
        static MeterView from(Meter meter) {
            return new MeterView(meter.getId(), meter.getExternalId(), meter.getDisplayName(), meter.getCreatedAt());
        }
    }
    public record ObservationView(UUID id, UUID meterId, Instant intervalStartUtc,
                                  BigDecimal consumptionKwh, String sourceName, Instant createdAt) {
        static ObservationView from(Observation observation) {
            return new ObservationView(observation.getId(), observation.getMeter().getId(),
                observation.getIntervalStartUtc(), observation.getConsumptionKwh(),
                observation.getSourceName(), observation.getCreatedAt());
        }
    }

    @PostMapping
    public ResponseEntity<MeterView> create(@RequestBody MeterRequest request) {
        MeterView body = MeterView.from(service.createMeter(request.externalId(), request.displayName()));
        return ResponseEntity.created(URI.create("/api/v1/meters/" + body.id())).body(body);
    }

    @GetMapping
    public Page<MeterView> list(@RequestParam(defaultValue = "0") int page,
                                @RequestParam(defaultValue = "50") int size) {
        return service.listMeters(page, size).map(MeterView::from);
    }

    @GetMapping("/{meterId}")
    public MeterView get(@PathVariable UUID meterId) {
        return MeterView.from(service.getMeter(meterId));
    }

    @PostMapping("/{meterId}/observations")
    public ResponseEntity<ObservationView> createObservation(@PathVariable UUID meterId,
                                                              @RequestBody ObservationRequest request) {
        ObservationView body = ObservationView.from(service.addObservation(
            meterId, request.intervalStartUtc(), request.consumptionKwh(), request.sourceName()));
        return ResponseEntity.created(URI.create("/api/v1/meters/" + meterId + "/observations/" + body.id()))
            .body(body);
    }

    @GetMapping("/{meterId}/observations/{observationId}")
    public ObservationView getObservation(@PathVariable UUID meterId,
                                          @PathVariable UUID observationId) {
        return ObservationView.from(service.getObservation(meterId, observationId));
    }

    @GetMapping("/{meterId}/observations")
    public Page<ObservationView> observations(@PathVariable UUID meterId,
                                              @RequestParam(required = false) Instant from,
                                              @RequestParam(required = false) Instant to,
                                              @RequestParam(defaultValue = "0") int page,
                                              @RequestParam(defaultValue = "50") int size) {
        return service.listObservations(meterId, from, to, page, size).map(ObservationView::from);
    }
}
