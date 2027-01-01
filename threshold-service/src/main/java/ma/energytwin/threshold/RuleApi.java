package ma.energytwin.threshold;

import java.net.URI;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/alerts/rules")
public class RuleApi {
    private final RuleService service;
    private final MeterClient meters;

    public RuleApi(RuleService service) {
        this(service, null);
    }

    @Autowired
    public RuleApi(RuleService service, MeterClient meters) {
        this.service = service;
        this.meters = meters;
    }

    @PostMapping
    public ResponseEntity<RuleDto.View> create(@RequestBody RuleDto.Create request) {
        RuleDto.View rule = service.create(request);
        return ResponseEntity.created(URI.create("/api/v1/alerts/rules/" + rule.id())).body(rule);
    }

    @GetMapping
    public Page<RuleDto.View> list(@RequestParam(name = "meter_id", required = false) UUID meterId,
                                   @RequestParam(defaultValue = "0") int page,
                                   @RequestParam(defaultValue = "50") int size) {
        if (ThresholdSecurityConfig.isRestrictedUser() && meters != null) {
            if (meterId != null) {
                meters.requireUserMeterAccess(meterId);
            } else {
                return service.listForMeters(meters.ownedMeterIds(), page, size);
            }
        }
        return service.list(meterId, page, size);
    }

    @GetMapping("/{id}")
    public RuleDto.View get(@PathVariable UUID id) {
        RuleDto.View rule = service.get(id);
        if (ThresholdSecurityConfig.isRestrictedUser() && meters != null) {
            meters.requireUserMeterAccess(rule.meterId());
        }
        return rule;
    }

    @PutMapping("/{id}")
    public RuleDto.View update(@PathVariable UUID id, @RequestBody RuleDto.Update request) {
        return service.update(id, request);
    }

    @PatchMapping("/{id}/activation")
    public RuleDto.View activation(@PathVariable UUID id, @RequestBody RuleDto.Activation request) {
        return service.setActive(id, request);
    }
}
