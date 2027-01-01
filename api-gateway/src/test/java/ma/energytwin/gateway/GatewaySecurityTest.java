package ma.energytwin.gateway;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webtestclient.autoconfigure.AutoConfigureWebTestClient;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureWebTestClient
class GatewaySecurityTest {

    private static HttpServer backend;
    private static final AtomicReference<String> LAST_AUTH_HEADER = new AtomicReference<>();

    @Autowired
    WebTestClient client;

    @MockitoBean
    ReactiveJwtDecoder jwtDecoder;

    @BeforeAll
    static void startBackend() throws IOException {
        backend = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        backend.createContext("/", exchange -> {
            LAST_AUTH_HEADER.set(exchange.getRequestHeaders().getFirst(HttpHeaders.AUTHORIZATION));
            byte[] body = "{\"ok\":true}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE);
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        backend.start();
    }

    @AfterAll
    static void stopBackend() {
        if (backend != null) {
            backend.stop(0);
        }
    }

    @DynamicPropertySource
    static void routes(DynamicPropertyRegistry registry) {
        String baseUrl = "http://127.0.0.1:" + backend.getAddress().getPort();
        registry.add("METER_URL", () -> baseUrl);
        registry.add("FORECAST_URL", () -> baseUrl);
        registry.add("THRESHOLD_URL", () -> baseUrl);
    }

    private Jwt token(String subject, String... roles) {
        return Jwt.withTokenValue("tok-" + subject)
            .header("alg", "RS256")
            .subject(subject)
            .issuedAt(Instant.now())
            .expiresAt(Instant.now().plusSeconds(300))
            .claim("realm_access", Map.of("roles", List.of(roles)))
            .build();
    }

    @Test
    void healthEndpointRemainsPublic() {
        client.get().uri("/actuator/health")
            .exchange()
            .expectStatus().isOk();
    }

    @Test
    void missingOrInvalidTokenReturns401() {
        when(jwtDecoder.decode(anyString())).thenReturn(Mono.error(new BadJwtException("expired")));

        client.get().uri("/api/v1/meters")
            .exchange()
            .expectStatus().isUnauthorized()
            .expectBody().jsonPath("$.error").isEqualTo("UNAUTHORIZED");

        client.get().uri("/api/v1/meters")
            .header(HttpHeaders.AUTHORIZATION, "Bearer expired-token")
            .exchange()
            .expectStatus().isUnauthorized();
    }

    @Test
    void userRoleCanReadAndRequestAsyncForecastsButIsForbiddenOnPrivilegedWrites() {
        when(jwtDecoder.decode("user-token")).thenReturn(Mono.just(token("user-1", "USER")));

        LAST_AUTH_HEADER.set(null);
        client.get().uri("/api/v1/meters")
            .header(HttpHeaders.AUTHORIZATION, "Bearer user-token")
            .exchange()
            .expectStatus().isOk()
            .expectBody().jsonPath("$.ok").isEqualTo(true);
        org.junit.jupiter.api.Assertions.assertEquals("Bearer user-token", LAST_AUTH_HEADER.get());

        client.post().uri("/api/v1/forecasts/requests")
            .header(HttpHeaders.AUTHORIZATION, "Bearer user-token")
            .contentType(MediaType.APPLICATION_JSON)
            .bodyValue("{\"meter_id\":\"00000000-0000-0000-0000-000000000001\"}")
            .exchange()
            .expectStatus().isOk();

        client.post().uri("/api/v1/meters")
            .header(HttpHeaders.AUTHORIZATION, "Bearer user-token")
            .contentType(MediaType.APPLICATION_JSON)
            .bodyValue("{\"externalId\":\"M1\",\"displayName\":\"M1\"}")
            .exchange()
            .expectStatus().isForbidden()
            .expectBody().jsonPath("$.error").isEqualTo("FORBIDDEN");

        client.post().uri("/api/v1/alerts/rules")
            .header(HttpHeaders.AUTHORIZATION, "Bearer user-token")
            .contentType(MediaType.APPLICATION_JSON)
            .bodyValue("{}")
            .exchange()
            .expectStatus().isForbidden();

        client.post().uri("/api/v1/alerts/evaluate")
            .header(HttpHeaders.AUTHORIZATION, "Bearer user-token")
            .contentType(MediaType.APPLICATION_JSON)
            .bodyValue("{}")
            .exchange()
            .expectStatus().isForbidden();

        client.post().uri("/api/v1/forecasts")
            .header(HttpHeaders.AUTHORIZATION, "Bearer user-token")
            .contentType(MediaType.APPLICATION_JSON)
            .bodyValue("{}")
            .exchange()
            .expectStatus().isForbidden();
    }

    @Test
    void operatorCanManageRulesAndObservationsButCannotCreateMeters() {
        when(jwtDecoder.decode("op-token")).thenReturn(Mono.just(token("op-1", "OPERATOR")));

        client.post().uri("/api/v1/alerts/rules")
            .header(HttpHeaders.AUTHORIZATION, "Bearer op-token")
            .contentType(MediaType.APPLICATION_JSON)
            .bodyValue("{}")
            .exchange()
            .expectStatus().isOk();

        client.post().uri("/api/v1/meters/00000000-0000-0000-0000-000000000001/observations")
            .header(HttpHeaders.AUTHORIZATION, "Bearer op-token")
            .contentType(MediaType.APPLICATION_JSON)
            .bodyValue("{}")
            .exchange()
            .expectStatus().isOk();

        client.post().uri("/api/v1/meters")
            .header(HttpHeaders.AUTHORIZATION, "Bearer op-token")
            .contentType(MediaType.APPLICATION_JSON)
            .bodyValue("{}")
            .exchange()
            .expectStatus().isForbidden();
    }

    @Test
    void adminCanCreateMetersAndAssignOwners() {
        when(jwtDecoder.decode("admin-token")).thenReturn(Mono.just(token("admin-1", "ADMIN")));

        client.post().uri("/api/v1/meters")
            .header(HttpHeaders.AUTHORIZATION, "Bearer admin-token")
            .contentType(MediaType.APPLICATION_JSON)
            .bodyValue("{\"externalId\":\"M1\",\"displayName\":\"M1\"}")
            .exchange()
            .expectStatus().isOk();

        client.patch().uri("/api/v1/meters/00000000-0000-0000-0000-000000000001/owner")
            .header(HttpHeaders.AUTHORIZATION, "Bearer admin-token")
            .contentType(MediaType.APPLICATION_JSON)
            .bodyValue("{\"ownerSubject\":\"33333333-3333-4333-8333-333333333333\"}")
            .exchange()
            .expectStatus().isOk();
    }
}
