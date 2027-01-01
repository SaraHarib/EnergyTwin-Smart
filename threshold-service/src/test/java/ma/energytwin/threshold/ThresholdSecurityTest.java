package ma.energytwin.threshold;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.sun.net.httpserver.HttpServer;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.web.server.ResponseStatusException;

@SpringBootTest(properties = {"spring.jpa.hibernate.ddl-auto=validate"})
@AutoConfigureMockMvc
class ThresholdSecurityTest extends ThresholdPostgresTestBase {

    @Autowired MockMvc mvc;
    @Autowired AlertRuleRepository rules;
    @Autowired AlertService alerts;
    @MockitoBean JwtDecoder jwtDecoder;
    @MockitoBean MeterClient meterClient;

    private static RequestPostProcessor token(String sub, String... roles) {
        var authorities = java.util.Arrays.stream(roles)
            .map(r -> new SimpleGrantedAuthority("ROLE_" + r))
            .toArray(org.springframework.security.core.GrantedAuthority[]::new);
        return jwt()
            .jwt(j -> j.subject(sub).claim("realm_access", Map.of("roles", List.of(roles))))
            .authorities(authorities);
    }

    @Test
    void enforcesAuthenticationRolesAndUserMeterScoping() throws Exception {
        UUID ownMeter = UUID.randomUUID();
        UUID otherMeter = UUID.randomUUID();
        var ruleOwn = rules.saveAndFlush(new AlertRule(ownMeter, new BigDecimal("1.5"), Comparison.GT));
        var ruleOther = rules.saveAndFlush(new AlertRule(otherMeter, new BigDecimal("1.5"), Comparison.GT));
        Instant hour = Instant.now().truncatedTo(ChronoUnit.HOURS);
        var evalOwn = alerts.evaluate(new ForecastClient.Forecast(
            UUID.randomUUID(), ownMeter, "SUCCEEDED", hour.minusSeconds(3600), hour,
            "lstm-v4", "v4", new BigDecimal("2.5")));
        var evalOther = alerts.evaluate(new ForecastClient.Forecast(
            UUID.randomUUID(), otherMeter, "SUCCEEDED", hour.minusSeconds(3600), hour,
            "lstm-v4", "v4", new BigDecimal("2.5")));
        UUID ownAlertId = evalOwn.created_alert_ids().getFirst();
        UUID otherAlertId = evalOther.created_alert_ids().getFirst();

        doNothing().when(meterClient).requireUserMeterAccess(ownMeter);
        doThrow(new ResponseStatusException(HttpStatus.FORBIDDEN, "Not owner"))
            .when(meterClient).requireUserMeterAccess(otherMeter);
        when(meterClient.ownedMeterIds()).thenReturn(List.of(ownMeter));

        // Missing token -> 401
        mvc.perform(get("/api/v1/alerts")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/alerts/rules")).andExpect(status().isUnauthorized());

        // USER can read only their own alerts and rules
        mvc.perform(get("/api/v1/alerts").with(token("user-1", "USER")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.total_elements").value(1))
            .andExpect(jsonPath("$.content[0].id").value(ownAlertId.toString()));

        mvc.perform(get("/api/v1/alerts/{id}", ownAlertId).with(token("user-1", "USER")))
            .andExpect(status().isOk());

        mvc.perform(get("/api/v1/alerts/{id}", otherAlertId).with(token("user-1", "USER")))
            .andExpect(status().isForbidden());

        mvc.perform(get("/api/v1/alerts").param("meter_id", otherMeter.toString()).with(token("user-1", "USER")))
            .andExpect(status().isForbidden());

        mvc.perform(get("/api/v1/alerts/rules/{id}", ruleOwn.getId()).with(token("user-1", "USER")))
            .andExpect(status().isOk());

        mvc.perform(get("/api/v1/alerts/rules/{id}", ruleOther.getId()).with(token("user-1", "USER")))
            .andExpect(status().isForbidden());

        // USER cannot create rules, evaluate, acknowledge, or resolve -> 403
        mvc.perform(post("/api/v1/alerts/rules")
                .with(token("user-1", "USER"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"meter_id\":\"" + ownMeter + "\",\"threshold_kwh\":2.0,\"comparison\":\"GT\"}"))
            .andExpect(status().isForbidden());

        mvc.perform(post("/api/v1/alerts/{id}/acknowledge", ownAlertId)
                .with(token("user-1", "USER"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"actor_label\":\"user-1\"}"))
            .andExpect(status().isForbidden());

        // OPERATOR can acknowledge and resolve alerts
        mvc.perform(post("/api/v1/alerts/{id}/acknowledge", ownAlertId)
                .with(token("op-1", "OPERATOR"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"actor_label\":\"operateur-1\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("ACKNOWLEDGED"));

        mvc.perform(post("/api/v1/alerts/{id}/resolve", ownAlertId)
                .with(token("op-1", "OPERATOR"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"actor_label\":\"operateur-1\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("RESOLVED"));
    }

    @Test
    void internalTokenProviderAttachesBearerTokenToMeterAndForecastClients() throws Exception {
        AtomicReference<String> meterAuth = new AtomicReference<>();
        AtomicReference<String> forecastAuth = new AtomicReference<>();
        UUID meterId = UUID.randomUUID();
        UUID forecastId = UUID.randomUUID();
        Instant hour = Instant.now().truncatedTo(ChronoUnit.HOURS);

        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        try {
            server.createContext("/token", exchange -> {
                byte[] resp = "{\"access_token\":\"threshold-svc-jwt\",\"expires_in\":300}".getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().add(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE);
                exchange.sendResponseHeaders(200, resp.length);
                exchange.getResponseBody().write(resp);
                exchange.close();
            });
            server.createContext("/api/v1/meters/", exchange -> {
                meterAuth.set(exchange.getRequestHeaders().getFirst(HttpHeaders.AUTHORIZATION));
                byte[] resp = ("{\"id\":\"" + meterId + "\"}").getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().add(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE);
                exchange.sendResponseHeaders(200, resp.length);
                exchange.getResponseBody().write(resp);
                exchange.close();
            });
            server.createContext("/api/v1/forecasts/", exchange -> {
                forecastAuth.set(exchange.getRequestHeaders().getFirst(HttpHeaders.AUTHORIZATION));
                String json = "{\"id\":\"" + forecastId + "\",\"meter_id\":\"" + meterId + "\","
                    + "\"status\":\"SUCCEEDED\",\"issued_at\":\"" + hour.minusSeconds(120) + "\","
                    + "\"forecast_for\":\"" + hour + "\",\"model_id\":\"lstm-v4\","
                    + "\"model_version\":\"4.0\",\"predicted_kwh\":1.75}";
                byte[] resp = json.getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().add(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE);
                exchange.sendResponseHeaders(200, resp.length);
                exchange.getResponseBody().write(resp);
                exchange.close();
            });
            server.start();

            String base = "http://127.0.0.1:" + server.getAddress().getPort();
            InternalTokenProvider provider = new InternalTokenProvider(base + "/token", "energytwin-internal-client", "secret");
            MeterClient mc = new MeterClient(base, provider);
            ForecastClient fc = new ForecastClient(base, provider);

            mc.requireMeter(meterId);
            var fetched = fc.fetch(forecastId);

            assertEquals("Bearer threshold-svc-jwt", meterAuth.get());
            assertEquals("Bearer threshold-svc-jwt", forecastAuth.get());
            assertEquals(forecastId, fetched.id());
        } finally {
            server.stop(0);
        }
    }
}
