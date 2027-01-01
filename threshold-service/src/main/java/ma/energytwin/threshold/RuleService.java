package ma.energytwin.threshold;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class RuleService {
    private final AlertRuleRepository rules;
    private final MeterClient meters;

    public RuleService(AlertRuleRepository rules, MeterClient meters) {
        this.rules = rules; this.meters = meters;
    }

    @Transactional
    public RuleDto.View create(RuleDto.Create request) {
        if (request == null || request.meterId() == null) bad("meterId is required");
        checkThreshold(request.thresholdKwh());
        if (request.comparison() == null) bad("comparison is required");
        meters.requireMeter(request.meterId());
        return RuleDto.View.from(rules.saveAndFlush(
            new AlertRule(request.meterId(), request.thresholdKwh(), request.comparison())));
    }

    @Transactional(readOnly = true)
    public RuleDto.View get(UUID id) { return RuleDto.View.from(find(id)); }

    @Transactional(readOnly = true)
    public Page<RuleDto.View> list(UUID meterId, int page, int size) {
        if (page < 0 || size < 1 || size > 200) bad("page >= 0 and 1 <= size <= 200 required");
        PageRequest pagination = PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "createdAt"));
        return (meterId == null ? rules.findAll(pagination) : rules.findByMeterId(meterId, pagination))
            .map(RuleDto.View::from);
    }

    @Transactional(readOnly = true)
    public Page<RuleDto.View> listForMeters(List<UUID> meterIds, int page, int size) {
        if (page < 0 || size < 1 || size > 200) bad("page >= 0 and 1 <= size <= 200 required");
        PageRequest pagination = PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "createdAt"));
        if (meterIds == null || meterIds.isEmpty()) {
            return new PageImpl<>(List.of(), pagination, 0);
        }
        return rules.findByMeterIdIn(meterIds, pagination).map(RuleDto.View::from);
    }

    @Transactional
    public RuleDto.View update(UUID id, RuleDto.Update request) {
        if (request == null) bad("Request body is required");
        checkThreshold(request.thresholdKwh());
        if (request.comparison() == null || request.active() == null) bad("comparison and active are required");
        AlertRule rule = find(id);
        checkVersion(rule, request.version());
        rule.revise(request.thresholdKwh(), request.comparison(), request.active());
        return RuleDto.View.from(rules.saveAndFlush(rule));
    }

    @Transactional
    public RuleDto.View setActive(UUID id, RuleDto.Activation request) {
        if (request == null || request.active() == null) bad("active is required");
        AlertRule rule = find(id);
        checkVersion(rule, request.version());
        rule.revise(rule.getThresholdKwh(), rule.getComparison(), request.active());
        return RuleDto.View.from(rules.saveAndFlush(rule));
    }

    private AlertRule find(UUID id) {
        return rules.findById(id).orElseThrow(() ->
            new ResponseStatusException(HttpStatus.NOT_FOUND, "Rule not found"));
    }

    private static void checkVersion(AlertRule rule, Long expected) {
        if (expected == null || expected < 1) bad("version must be a positive integer");
        if (rule.getVersion() != expected) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Rule version is stale");
        }
    }

    private static void checkThreshold(BigDecimal value) {
        if (value == null || value.signum() < 0 || value.scale() > 6 ||
            value.precision() - value.scale() > 8) {
            bad("thresholdKwh must be nonnegative with at most 8 integer and 6 fractional digits");
        }
    }

    private static void bad(String message) {
        throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, message);
    }
}
