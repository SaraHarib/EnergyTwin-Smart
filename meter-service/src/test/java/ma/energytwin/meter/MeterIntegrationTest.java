package ma.energytwin.meter;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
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
    @MockitoBean JwtDecoder jwtDecoder;

    private static RequestPostProcessor token(String subject, String... roles) {
        var authorities = java.util.Arrays.stream(roles)
            .map(role -> new SimpleGrantedAuthority("ROLE_" + role))
            .toArray(org.springframework.security.core.GrantedAuthority[]::new);
        return jwt()
            .jwt(j -> j.subject(subject).claim("realm_access", Map.of("roles", List.of(roles))))
            .authorities(authorities);
    }

    private static RequestPostProcessor adminJwt() {
        return token("11111111-1111-4111-8111-111111111111", "ADMIN");
    }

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
    void flywayRunsAllVersionsOnFreshPostgresAndCreatesConstraints() {
        Integer count = jdbc.queryForObject(
            "SELECT count(*) FROM flyway_schema_history WHERE success = true AND version IN ('1', '2', '3')",
            Integer.class);
        assertEquals(3, count);
        Integer tables = jdbc.queryForObject(
            "SELECT count(*) FROM information_schema.tables WHERE table_schema = 'public' " +
            "AND table_name IN ('meters', 'observations', 'service_events')", Integer.class);
        assertEquals(3, tables);
    }

    @Test
    void createListAndReadObservationsViaHttpBackedByRealDatabase() throws Exception {
        Meter meter = newMeter();
        String id = meter.getId().toString();
        mvc.perform(get("/api/v1/meters/{id}", id).with(adminJwt()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.externalId").value(meter.getExternalId()));

        String payload = "{\"intervalStartUtc\":\"2026-12-20T10:00:00Z\"," +
            "\"consumptionKwh\":0.8,\"sourceName\":\"integration\"}";
        mvc.perform(post("/api/v1/meters/{id}/observations", id)
                .with(adminJwt())
                .contentType(MediaType.APPLICATION_JSON).content(payload))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.consumptionKwh").value(0.8));
        mvc.perform(get("/api/v1/meters/{id}/observations", id)
                .with(adminJwt())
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
                .with(adminJwt())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"externalId\":\"\",\"displayName\":\"x\"}"))
            .andExpect(status().isBadRequest());
        mvc.perform(post("/api/v1/meters")
                .with(adminJwt())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"externalId\":\"" + meter.getExternalId() + "\",\"displayName\":\"x\"}"))
            .andExpect(status().isConflict());
        mvc.perform(get("/api/v1/meters").with(adminJwt()).param("page", "-1"))
            .andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/meters").with(adminJwt()).param("size", "201"))
            .andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/meters/{id}", UUID.randomUUID()).with(adminJwt()))
            .andExpect(status().isNotFound());
        mvc.perform(post("/api/v1/meters/{id}/observations", id)
                .with(adminJwt())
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
        mvc.perform(multipart(url, meter.getId()).file(csv(body)).param("dryRun", "true").with(adminJwt()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.ready").value(2))
            .andExpect(jsonPath("$.rejected").value(1))
            .andExpect(jsonPath("$.created").value(0));
        assertEquals(0, observations(meter.getId()));

        mvc.perform(multipart(url, meter.getId()).file(csv(body)).param("dryRun", "false").with(adminJwt()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.created").value(2))
            .andExpect(jsonPath("$.rejected").value(1));
        assertEquals(2, observations(meter.getId()));
        mvc.perform(multipart(url, meter.getId()).file(csv(body)).param("dryRun", "false").with(adminJwt()))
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
                .param("dryRun", "false")
                .with(adminJwt()))
            .andExpect(status().isBadRequest());
        StringBuilder many = new StringBuilder("interval_start_utc,consumption_kwh,source_name\n");
        for (int i = 0; i < 1001; i++) {
            many.append("2026-12-20T10:00:00Z,0.8,csv\n");
        }
        mvc.perform(multipart(path, meter.getId()).file(csv(many.toString()))
                .param("dryRun", "false")
                .with(adminJwt()))
            .andExpect(status().isBadRequest());
        byte[] invalidUtf8 = new byte[] {(byte) 0xC3, (byte) 0x28};
        mvc.perform(multipart(path, meter.getId()).file(
                new MockMultipartFile("file", "bad.csv", "text/csv", invalidUtf8))
                .with(adminJwt()))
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

    @Test
    void securityEnforcesAuthenticationRolesAndPerUserMeterOwnership() throws Exception {
        String user1 = "33333333-3333-4333-8333-333333333333";
        String user2 = "44444444-4444-4444-8444-444444444444";

        // 401 when unauthenticated
        mvc.perform(get("/api/v1/meters")).andExpect(status().isUnauthorized());

        // Admin creates meters with owners and assigns ownership via PATCH
        Meter meterUser1 = service.createMeter("ext-u1-" + UUID.randomUUID(), "Maison User 1", user1);
        Meter meterUser2 = service.createMeter("ext-u2-" + UUID.randomUUID(), "Maison User 2", null);

        mvc.perform(patch("/api/v1/meters/{id}/owner", meterUser2.getId())
                .with(adminJwt())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"ownerSubject\":\"" + user2 + "\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.ownerSubject").value(user2));

        // USER sees only their own meters and gets 403 on another user's meter or observations
        mvc.perform(get("/api/v1/meters").with(token(user1, "USER")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalElements").value(1))
            .andExpect(jsonPath("$.content[0].id").value(meterUser1.getId().toString()));

        mvc.perform(get("/api/v1/meters/{id}", meterUser1.getId()).with(token(user1, "USER")))
            .andExpect(status().isOk());

        mvc.perform(get("/api/v1/meters/{id}", meterUser2.getId()).with(token(user1, "USER")))
            .andExpect(status().isForbidden());

        mvc.perform(get("/api/v1/meters/{id}/observations", meterUser2.getId()).with(token(user1, "USER")))
            .andExpect(status().isForbidden());

        // USER cannot create meters or add observations (403)
        mvc.perform(post("/api/v1/meters")
                .with(token(user1, "USER"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"externalId\":\"forbidden-1\",\"displayName\":\"Denied\"}"))
            .andExpect(status().isForbidden());

        mvc.perform(post("/api/v1/meters/{id}/observations", meterUser1.getId())
                .with(token(user1, "USER"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"intervalStartUtc\":\"2026-12-20T10:00:00Z\",\"consumptionKwh\":1.0,\"sourceName\":\"user\"}"))
            .andExpect(status().isForbidden());

        // INTERNAL_SERVICE can read all meters and observations, but cannot mutate
        mvc.perform(get("/api/v1/meters/{id}", meterUser1.getId()).with(token("svc-internal", "INTERNAL_SERVICE")))
            .andExpect(status().isOk());
        mvc.perform(get("/api/v1/meters/{id}/observations", meterUser2.getId()).with(token("svc-internal", "INTERNAL_SERVICE")))
            .andExpect(status().isOk());
        mvc.perform(post("/api/v1/meters/{id}/observations", meterUser1.getId())
                .with(token("svc-internal", "INTERNAL_SERVICE"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"intervalStartUtc\":\"2026-12-20T10:00:00Z\",\"consumptionKwh\":1.0,\"sourceName\":\"svc\"}"))
            .andExpect(status().isForbidden());

        // OPERATOR can add observations, cannot create meters
        mvc.perform(post("/api/v1/meters/{id}/observations", meterUser1.getId())
                .with(token("22222222-2222-4222-8222-222222222222", "OPERATOR"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"intervalStartUtc\":\"2026-12-20T10:00:00Z\",\"consumptionKwh\":1.1,\"sourceName\":\"op\"}"))
            .andExpect(status().isCreated());
        mvc.perform(post("/api/v1/meters")
                .with(token("22222222-2222-4222-8222-222222222222", "OPERATOR"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"externalId\":\"op-denied\",\"displayName\":\"Denied\"}"))
            .andExpect(status().isForbidden());
    }
}
