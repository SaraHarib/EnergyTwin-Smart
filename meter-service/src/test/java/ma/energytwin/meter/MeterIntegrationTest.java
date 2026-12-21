package ma.energytwin.meter;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Integration tests use a disposable PostgreSQL 17 Testcontainer, NEVER meter_db from Compose. */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
@Transactional
class MeterIntegrationTest {
    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17-alpine")
        .withDatabaseName("meter_it")
        .withUsername("meter_it")
        .withPassword("meter_it");

    @DynamicPropertySource
    static void postgresProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
    }

    @Autowired MockMvc mvc;
    @Autowired MeterService service;
    @Autowired JdbcTemplate jdbc;

    private Meter newMeter() {
        return service.createMeter("integration-" + UUID.randomUUID(), "Integration house");
    }

    private MockMultipartFile csv(String body) {
        return new MockMultipartFile("file", "hourly.csv", "text/csv", body.getBytes(StandardCharsets.UTF_8));
    }

    private int observations(UUID id) {
        return jdbc.queryForObject("SELECT count(*) FROM observations WHERE meter_id = ?", Integer.class, id);
    }

    @Test
    void flywayRunsBothVersionsOnFreshPostgresAndCreatesConstraints() {
        Integer count = jdbc.queryForObject(
            "SELECT count(*) FROM flyway_schema_history WHERE success = true AND version IN ('1', '2')",
            Integer.class);
        assertEquals(2, count);
        Integer tables = jdbc.queryForObject(
            "SELECT count(*) FROM information_schema.tables WHERE table_schema = 'public' " +
            "AND table_name IN ('meters', 'observations', 'service_events')", Integer.class);
        assertEquals(3, tables);
    }

    @Test
    void createListAndReadObservationsViaHttpBackedByRealDatabase() throws Exception {
        Meter meter = newMeter();
        String id = meter.getId().toString();
        mvc.perform(get("/api/v1/meters/{id}", id))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.externalId").value(meter.getExternalId()));

        String payload = "{\"intervalStartUtc\":\"2026-12-20T10:00:00Z\"," +
            "\"consumptionKwh\":0.8,\"sourceName\":\"integration\"}";
        mvc.perform(post("/api/v1/meters/{id}/observations", id)
                .contentType(MediaType.APPLICATION_JSON).content(payload))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.consumptionKwh").value(0.8));
        mvc.perform(get("/api/v1/meters/{id}/observations", id)
                .param("page", "0").param("size", "10"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalElements").value(1));
        assertEquals(1, observations(meter.getId()));
    }

    @Test
    void errorsReturnHttp400404And409WithoutInsertingInvalidRows() throws Exception {
        Meter meter = newMeter();
        String id = meter.getId().toString();
        mvc.perform(post("/api/v1/meters")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"externalId\":\"\",\"displayName\":\"x\"}"))
            .andExpect(status().isBadRequest());
        mvc.perform(post("/api/v1/meters")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"externalId\":\"" + meter.getExternalId() + "\",\"displayName\":\"x\"}"))
            .andExpect(status().isConflict());
        mvc.perform(get("/api/v1/meters").param("page", "-1"))
            .andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/meters").param("size", "201"))
            .andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/meters/{id}", UUID.randomUUID()))
            .andExpect(status().isNotFound());
        mvc.perform(post("/api/v1/meters/{id}/observations", id)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"intervalStartUtc\":\"2026-12-20T10:30:00Z\"," +
                    "\"consumptionKwh\":-0.1,\"sourceName\":\"bad\"}"))
            .andExpect(status().isBadRequest());
        assertEquals(0, observations(meter.getId()));
    }

    @Test
    void csvPreviewPersistsNothingImportIsIdempotentAndInvalidRowIsRejected() throws Exception {
        Meter meter = newMeter();
        String body = "interval_start_utc,consumption_kwh,source_name\n" +
            "2026-12-20T10:00:00Z,0.800000,csv\n" +
            "2026-12-20T11:00:00Z,1.250000,csv\n" +
            "2026-12-20T11:30:00Z,1.0,csv\n";
        String url = "/api/v1/meters/{id}/observations/import";
        mvc.perform(multipart(url, meter.getId()).file(csv(body)).param("dryRun", "true"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.ready").value(2))
            .andExpect(jsonPath("$.rejected").value(1))
            .andExpect(jsonPath("$.created").value(0));
        assertEquals(0, observations(meter.getId()));

        mvc.perform(multipart(url, meter.getId()).file(csv(body)).param("dryRun", "false"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.created").value(2))
            .andExpect(jsonPath("$.rejected").value(1));
        assertEquals(2, observations(meter.getId()));
        mvc.perform(multipart(url, meter.getId()).file(csv(body)).param("dryRun", "false"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.skipped").value(2))
            .andExpect(jsonPath("$.created").value(0));
        assertEquals(2, observations(meter.getId()));
    }

    @Test
    void oversizedInvalidAndMalformedCsvNeverWriteToDatabase() throws Exception {
        Meter meter = newMeter();
        String path = "/api/v1/meters/{id}/observations/import";
        mvc.perform(multipart(path, meter.getId())
                .file(csv("bad_header\n2026-12-20T10:00:00Z\n"))
                .param("dryRun", "false"))
            .andExpect(status().isBadRequest());
        StringBuilder many = new StringBuilder("interval_start_utc,consumption_kwh,source_name\n");
        for (int i = 0; i < 1001; i++) {
            many.append("2026-12-20T10:00:00Z,0.8,csv\n");
        }
        mvc.perform(multipart(path, meter.getId()).file(csv(many.toString()))
                .param("dryRun", "false"))
            .andExpect(status().isBadRequest());
        byte[] invalidUtf8 = new byte[] {(byte) 0xC3, (byte) 0x28};
        mvc.perform(multipart(path, meter.getId()).file(
                new MockMultipartFile("file", "bad.csv", "text/csv", invalidUtf8)))
            .andExpect(status().isBadRequest());
        assertEquals(0, observations(meter.getId()));
    }

    @Test
    void uniqueMeterHourConstraintIsEnforcedByPostgresql() {
        Meter meter = newMeter();
        Instant hour = Instant.parse("2026-12-20T10:00:00Z");
        service.addObservation(meter.getId(), hour, new BigDecimal("0.800000"), "it");
        assertThrows(DataIntegrityViolationException.class, () -> jdbc.update(
            "INSERT INTO observations(id,meter_id,interval_start_utc,consumption_kwh,source_name) " +
            "VALUES (?, ?, ?, ?, ?)",
            UUID.randomUUID(), meter.getId(), java.sql.Timestamp.from(hour),
            new BigDecimal("1.500000"), "duplicate"));
    }
}
