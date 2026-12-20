package ma.energytwin.threshold;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.math.BigDecimal;
import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.client.RestClient;

class RuleApiTest {
    private AlertRuleRepository repository;
    private StubMeter meter;
    private Map<UUID, AlertRule> stored;
    private MockMvc mvc;

    @BeforeEach void setUp() {
        stored = new HashMap<>();
        repository = (AlertRuleRepository) Proxy.newProxyInstance(getClass().getClassLoader(),
            new Class<?>[]{AlertRuleRepository.class}, (proxy, method, args) -> switch (method.getName()) {
                case "saveAndFlush" -> {
                    AlertRule rule = (AlertRule) args[0]; stored.put(rule.getId(), rule); yield rule;
                }
                case "findById" -> Optional.ofNullable(stored.get(args[0]));
                default -> throw new UnsupportedOperationException(method.getName());
            });
        meter = new StubMeter();
        RuleService service = new RuleService(repository, meter);
        mvc = MockMvcBuilders.standaloneSetup(new RuleApi(service))
            .setControllerAdvice(new RuleErrorAdvice()).build();
    }

    @Test void createValidatesMeterAndReturnsVersionedRule() throws Exception {
        UUID id = UUID.randomUUID();
        mvc.perform(post("/api/v1/alerts/rules").contentType(MediaType.APPLICATION_JSON)
                .content("{\"meter_id\":\"" + id + "\",\"threshold_kwh\":2.5,\"comparison\":\"GT\"}"))
            .andExpect(status().isCreated()).andExpect(jsonPath("$.meter_id").value(id.toString()))
            .andExpect(jsonPath("$.version").value(1)).andExpect(jsonPath("$.active").value(true));
        assertEquals(id, meter.lastChecked);
        assertEquals(1, stored.size());
    }

    @Test void invalidThresholdDoesNotContactMeter() throws Exception {
        mvc.perform(post("/api/v1/alerts/rules").contentType(MediaType.APPLICATION_JSON)
                .content("{\"meter_id\":\"" + UUID.randomUUID() + "\",\"threshold_kwh\":-1,\"comparison\":\"GT\"}"))
            .andExpect(status().isUnprocessableEntity());
        assertNull(meter.lastChecked);
    }

    @Test void updateRequiresCurrentVersionAndPreservesMeterIdentity() throws Exception {
        AlertRule rule = new AlertRule(UUID.randomUUID(), new BigDecimal("2.000000"), Comparison.GT);
        stored.put(rule.getId(), rule);
        mvc.perform(put("/api/v1/alerts/rules/{id}", rule.getId()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"threshold_kwh\":3,\"comparison\":\"GTE\",\"active\":false,\"version\":2}"))
            .andExpect(status().isConflict());
        mvc.perform(put("/api/v1/alerts/rules/{id}", rule.getId()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"threshold_kwh\":3,\"comparison\":\"GTE\",\"active\":false,\"version\":1}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.threshold_kwh").value(3))
            .andExpect(jsonPath("$.active").value(false));
        assertEquals(rule.getMeterId(), stored.get(rule.getId()).getMeterId());
        assertNull(meter.lastChecked);
    }

    @Test void activationAndMissingRule() throws Exception {
        AlertRule rule = new AlertRule(UUID.randomUUID(), BigDecimal.ONE, Comparison.GT);
        stored.put(rule.getId(), rule);
        mvc.perform(patch("/api/v1/alerts/rules/{id}/activation", rule.getId())
                .contentType(MediaType.APPLICATION_JSON).content("{\"active\":false,\"version\":1}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.active").value(false));
        mvc.perform(get("/api/v1/alerts/rules/{id}", UUID.randomUUID())).andExpect(status().isNotFound());
    }

    private static class StubMeter extends MeterClient {
        UUID lastChecked;
        StubMeter() { super(RestClient.builder().build()); }
        @Override public void requireMeter(UUID id) { lastChecked = id; }
    }
}
