package ma.energytwin.threshold;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest(properties = {
    "spring.datasource.url=${THRESHOLD_TEST_DB_URL}",
    "spring.datasource.username=${THRESHOLD_TEST_DB_USER}",
    "spring.datasource.password=${THRESHOLD_TEST_DB_PASSWORD}",
    "spring.jpa.hibernate.ddl-auto=validate"
})
class AlertPersistenceTest {
    @Autowired AlertRuleRepository rules;
    @Autowired AlertRepository alerts;
    @Autowired AlertEventRepository events;
    @Autowired JdbcTemplate jdbc;
    @Autowired DataSource dataSource;
    @Autowired TransactionTemplate transactions;

    @Test void flywaySnapshotsUniquenessAndEventHistory() {
        assertEquals("2", Flyway.configure().dataSource(dataSource).load().info().current().getVersion().getVersion());
        UUID meterId = UUID.randomUUID();
        AlertRule rule = rules.saveAndFlush(new AlertRule(meterId, new BigDecimal("2.500000"), Comparison.GT));
        UUID forecastId = UUID.randomUUID();
        Alert alert = alerts.saveAndFlush(new Alert(rule, forecastId, Instant.parse("2026-12-20T10:00:00Z"),
            "persistence-v1", "1", new BigDecimal("3.000000")));
        assertEquals(alert.getId(), alerts.findByRuleIdAndForecastId(rule.getId(), forecastId).orElseThrow().getId());
        assertThrows(DataIntegrityViolationException.class, () -> alerts.saveAndFlush(new Alert(rule, forecastId,
            Instant.parse("2026-12-20T10:00:00Z"), "persistence-v1", "1", new BigDecimal("3.000000"))));

        transactions.executeWithoutResult(tx -> {
            AlertRule current = rules.findById(rule.getId()).orElseThrow();
            current.revise(new BigDecimal("4.000000"), Comparison.GTE, true);
            rules.saveAndFlush(current);
        });
        Alert saved = alerts.findById(alert.getId()).orElseThrow();
        assertEquals(new BigDecimal("2.500000"), saved.getThresholdSnapshotKwh());
        assertEquals(Comparison.GT, saved.getComparisonSnapshot());
        assertEquals(1, saved.getRuleVersion());

        Instant at = Instant.now();
        AlertEvent event = events.saveAndFlush(new AlertEvent(saved, "ACKNOWLEDGE", AlertStatus.OPEN,
            AlertStatus.ACKNOWLEDGED, "test-actor", at));
        assertEquals(1, events.findByAlertIdOrderByOccurredAtAsc(alert.getId()).size());
        assertThrows(Exception.class, () -> jdbc.update("DELETE FROM alert_events WHERE id = ?", event.getId()));
        assertThrows(Exception.class, () -> jdbc.update("UPDATE alerts SET threshold_snapshot_kwh = 9 WHERE id = ?", alert.getId()));
        assertThrows(Exception.class, () -> jdbc.update("DELETE FROM alerts WHERE id = ?", alert.getId()));
        assertEquals(1, events.findByAlertIdOrderByOccurredAtAsc(alert.getId()).size());
    }
}
