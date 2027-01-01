package ma.energytwin.forecast;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.AmqpAdmin;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.web.server.ResponseStatusException;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

@SpringBootTest(properties = {
    "energytwin.messaging.enabled=true",
    "spring.rabbitmq.listener.simple.auto-startup=false"
})
@AutoConfigureMockMvc
@Testcontainers
class ForecastSecurityTest {
    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17-alpine")
        .withDatabaseName("forecast_sec_it")
        .withUsername("forecast_sec")
        .withPassword("forecast_sec");

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @Autowired MockMvc mvc;
    @MockitoBean JwtDecoder jwtDecoder;
    @MockitoBean MeterAccessClient meterAccess;
    @MockitoBean ForecastOutboxPublisher outboxPublisher;
    @MockitoBean RabbitTemplate rabbitTemplate;
    @MockitoBean AmqpAdmin amqpAdmin;

    private static RequestPostProcessor token(String sub, String... roles) {
        var authorities = java.util.Arrays.stream(roles)
            .map(r -> new SimpleGrantedAuthority("ROLE_" + r))
            .toArray(org.springframework.security.core.GrantedAuthority[]::new);
        return jwt()
            .jwt(j -> j.subject(sub).claim("realm_access", Map.of("roles", List.of(roles))))
            .authorities(authorities);
    }

    @Test
    void enforcesAuthRolesAndUserMeterOwnership() throws Exception {
        UUID ownMeter = UUID.randomUUID();
        UUID otherMeter = UUID.randomUUID();
        Instant currentHour = Instant.now().truncatedTo(ChronoUnit.HOURS);

        doNothing().when(meterAccess).requireMeterAccess(ownMeter);
        doThrow(new ResponseStatusException(HttpStatus.FORBIDDEN, "Not owner"))
            .when(meterAccess).requireMeterAccess(otherMeter);

        // Unauthenticated -> 401
        mvc.perform(get("/api/v1/forecasts")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/forecasts/requests")
                .header("Idempotency-Key", "k-unauth")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"meter_id\":\"" + ownMeter + "\"}"))
            .andExpect(status().isUnauthorized());

        // USER cannot call synchronous POST /api/v1/forecasts -> 403
        mvc.perform(post("/api/v1/forecasts")
                .with(token("user-1", "USER"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
            .andExpect(status().isForbidden());

        // USER can submit async forecast for own meter -> 202 and poll by request_id
        String createBody = "{\"meter_id\":\"" + ownMeter + "\",\"forecast_for\":\"" + currentHour + "\"}";
        var createResult = mvc.perform(post("/api/v1/forecasts/requests")
                .with(token("user-1", "USER"))
                .header("Idempotency-Key", "sec-key-" + ownMeter)
                .contentType(MediaType.APPLICATION_JSON)
                .content(createBody))
            .andExpect(status().isAccepted())
            .andExpect(jsonPath("$.status").value("PENDING"))
            .andReturn();

        String responseJson = createResult.getResponse().getContentAsString();
        String requestId = responseJson.replaceAll(".*\"request_id\":\"([^\"]+)\".*", "$1");

        mvc.perform(get("/api/v1/forecasts/requests/{id}", requestId)
                .with(token("user-1", "USER")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.request_id").value(requestId));

        // USER cannot submit or read forecasts for another user's meter -> 403
        mvc.perform(post("/api/v1/forecasts/requests")
                .with(token("user-1", "USER"))
                .header("Idempotency-Key", "sec-key-other-" + otherMeter)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"meter_id\":\"" + otherMeter + "\",\"forecast_for\":\"" + currentHour + "\"}"))
            .andExpect(status().isForbidden());

        mvc.perform(get("/api/v1/forecasts/requests")
                .param("meter_id", otherMeter.toString())
                .with(token("user-1", "USER")))
            .andExpect(status().isForbidden());

        // INTERNAL_SERVICE can read archived forecasts but cannot create async requests
        mvc.perform(get("/api/v1/forecasts")
                .with(token("svc", "INTERNAL_SERVICE")))
            .andExpect(status().isOk());
        mvc.perform(post("/api/v1/forecasts/requests")
                .with(token("svc", "INTERNAL_SERVICE"))
                .header("Idempotency-Key", "svc-denied")
                .contentType(MediaType.APPLICATION_JSON)
                .content(createBody))
            .andExpect(status().isForbidden());
    }

    @Test
    void internalTokenProviderAttachesBearerTokenToMeterObservationClients() throws Exception {
        AtomicReference<String> meterAuthHeader = new AtomicReference<>();
        AtomicReference<String> tokenRequestBody = new AtomicReference<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        try {
            server.createContext("/token", exchange -> {
                tokenRequestBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
                byte[] resp = "{\"access_token\":\"svc-jwt-123\",\"expires_in\":300}".getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().add(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE);
                exchange.sendResponseHeaders(200, resp.length);
                exchange.getResponseBody().write(resp);
                exchange.close();
            });
            server.createContext("/api/v1/meters/", exchange -> {
                meterAuthHeader.set(exchange.getRequestHeaders().getFirst(HttpHeaders.AUTHORIZATION));
                byte[] resp = "{\"content\":[],\"totalElements\":0}".getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().add(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE);
                exchange.sendResponseHeaders(200, resp.length);
                exchange.getResponseBody().write(resp);
                exchange.close();
            });
            server.start();
            String base = "http://127.0.0.1:" + server.getAddress().getPort();
            InternalTokenProvider provider = new InternalTokenProvider(base + "/token", "energytwin-internal-client", "test-secret");
            MeterActualObservationClient actualClient = new MeterActualObservationClient(base, provider);

            var result = actualClient.observationAt(UUID.randomUUID(), Instant.parse("2026-12-20T10:00:00Z"));
            assertTrue(result.isEmpty());
            assertEquals("Bearer svc-jwt-123", meterAuthHeader.get());
            assertTrue(tokenRequestBody.get().contains("grant_type=client_credentials"));
            assertTrue(tokenRequestBody.get().contains("client_id=energytwin-internal-client"));
        } finally {
            server.stop(0);
        }
    }
}
