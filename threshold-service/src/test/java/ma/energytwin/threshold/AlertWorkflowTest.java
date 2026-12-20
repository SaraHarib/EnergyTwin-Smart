package ma.energytwin.threshold;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.client.RestClient;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

@SpringBootTest(properties = {
    "spring.datasource.url=${THRESHOLD_TEST_DB_URL}",
    "spring.datasource.username=${THRESHOLD_TEST_DB_USER}",
    "spring.datasource.password=${THRESHOLD_TEST_DB_PASSWORD}",
    "spring.jpa.hibernate.ddl-auto=validate"
})
class AlertWorkflowTest {
    @Autowired AlertService service;
    @Autowired AlertRuleRepository rules;
    @Autowired AlertRepository alerts;
    final UUID meter = UUID.randomUUID();
    final UUID id = UUID.randomUUID();
    final Instant hour = Instant.now().truncatedTo(ChronoUnit.HOURS);

    AlertRule rule(String value, Comparison comparison, boolean active) {
        var rule = new AlertRule(meter, new BigDecimal(value), comparison);
        if (!active) rule.revise(rule.getThresholdKwh(), comparison, false);
        return rules.saveAndFlush(rule);
    }

    ForecastClient.Forecast fixture(Instant target) {
        return new ForecastClient.Forecast(id, meter, "SUCCEEDED", hour.minusSeconds(3600), target,
                "test-model", "test-version", new BigDecimal("2.000000"));
    }

    @Test void comparesEveryActiveRuleAndReportsEmptyResults() {
        var f = fixture(hour);
        assertEquals(AlertDto.Outcome.NO_ACTIVE_RULES, service.evaluate(f).outcome());
        rule("1", Comparison.GT, false);
        rule("2", Comparison.GT, true);
        rule("3", Comparison.GTE, true);
        var below = service.evaluate(f);
        assertEquals(2, below.evaluated_rules());
        assertEquals(AlertDto.Outcome.NO_THRESHOLD_EXCEEDED, below.outcome());
        rule("2", Comparison.GTE, true);
        rule("1", Comparison.GT, true);
        var result = service.evaluate(f);
        assertEquals(2, result.created_alert_ids().size());
        assertEquals(AlertDto.Timing.RETROSPECTIVE, result.timing());
    }

    @Test void concurrentRequestsReturnSameSnapshotEvenAfterRuleRevision() throws Exception {
        var original = rule("2", Comparison.GTE, true);
        var f = fixture(hour.plusSeconds(7200));
        var gate = new CyclicBarrier(2);
        try (var pool = Executors.newFixedThreadPool(2)) {
            Callable<AlertDto.Evaluation> task = () -> {
                gate.await(10, TimeUnit.SECONDS);
                return service.evaluate(f);
            };
            var first = pool.submit(task);
            var second = pool.submit(task);
            var a = first.get(15, TimeUnit.SECONDS);
            var b = second.get(15, TimeUnit.SECONDS);
            assertEquals(1, a.created_alert_ids().size() + b.created_alert_ids().size());
            var creator = a.created_alert_ids().isEmpty() ? b : a;
            var replay = creator == a ? b : a;
            assertEquals(creator.created_alert_ids(), replay.already_existing_alert_ids());
            assertEquals(AlertDto.Timing.ANTICIPATED, creator.timing());
            original.revise(BigDecimal.TEN, Comparison.GT, false);
            rules.saveAndFlush(original);
            assertEquals(creator.created_alert_ids(), service.evaluate(f).already_existing_alert_ids());
            var snapshot = service.detail(creator.created_alert_ids().getFirst()).alert();
            assertEquals(0, new BigDecimal("2").compareTo(snapshot.threshold_snapshot_kwh()));
            assertEquals(1, snapshot.rule_version());
            assertEquals(Comparison.GTE, snapshot.comparison_snapshot());
        }
    }

    @Test void restEvaluationAndAuditedTransitions() throws Exception {
        rule("1", Comparison.GT, true);
        var builder = RestClient.builder().baseUrl("http://forecast.test");
        var upstream = MockRestServiceServer.bindTo(builder).build();
        upstream.expect(requestTo("http://forecast.test/api/v1/forecasts/" + id)).andRespond(withSuccess("""
            {"id":"%s","meter_id":"%s","status":"SUCCEEDED","issued_at":"%s","forecast_for":"%s",
             "model_id":"test-model","model_version":"test-version","predicted_kwh":2}
            """.formatted(id, meter, hour.minusSeconds(3600), hour), MediaType.APPLICATION_JSON));
        var mvc = MockMvcBuilders.standaloneSetup(new ThresholdApi(service, new ForecastClient(builder.build()))).build();
        String base = "/api/v1/alerts";
        mvc.perform(post(base + "/evaluate").contentType(MediaType.APPLICATION_JSON)
                .content("{\"forecast_id\":\"" + id + "\"}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.created_alert_ids.length()").value(1));
        upstream.verify();
        var alert = alerts.findByForecastIdOrderByIdAsc(id).getFirst();
        String path = base + "/" + alert.getId();
        String actor = "{\"actor_label\":\"test-operator\"}";
        mvc.perform(post(path + "/resolve").contentType(MediaType.APPLICATION_JSON).content(actor))
                .andExpect(status().isConflict());
        mvc.perform(post(path + "/acknowledge").contentType(MediaType.APPLICATION_JSON).content(actor))
                .andExpect(status().isOk());
        mvc.perform(post(path + "/acknowledge").contentType(MediaType.APPLICATION_JSON).content(actor))
                .andExpect(status().isConflict());
        mvc.perform(post(path + "/resolve").contentType(MediaType.APPLICATION_JSON).content(actor))
                .andExpect(status().isOk());
        mvc.perform(get(path)).andExpect(status().isOk())
                .andExpect(jsonPath("$.history.length()").value(2))
                .andExpect(jsonPath("$.history[0].from_status").value("OPEN"))
                .andExpect(jsonPath("$.history[1].actor_label").value("test-operator"))
                .andExpect(jsonPath("$.alert.status").value("RESOLVED"));
        mvc.perform(get(base).param("meter_id", meter.toString()).param("status","RESOLVED").param("size","1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.total_elements").value(1));
    }
}
