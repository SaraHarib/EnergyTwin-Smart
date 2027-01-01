package ma.energytwin.forecast;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;

/** Acquires and caches OAuth2 client_credentials tokens for background & inter-service HTTP calls. */
@Component
class InternalTokenProvider {
    private final RestClient client;
    private final String tokenUri;
    private final String clientId;
    private final String clientSecret;

    private volatile String cachedToken;
    private volatile Instant expiresAt = Instant.EPOCH;

    @Autowired
    InternalTokenProvider(
            @Value("${energytwin.security.token-uri:}") String tokenUri,
            @Value("${energytwin.security.internal-client-id:energytwin-internal-client}") String clientId,
            @Value("${energytwin.security.internal-client-secret:}") String clientSecret) {
        this.tokenUri = tokenUri == null ? "" : tokenUri.trim();
        this.clientId = clientId == null ? "" : clientId.trim();
        this.clientSecret = clientSecret == null ? "" : clientSecret.trim();
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(2_000);
        factory.setReadTimeout(5_000);
        this.client = RestClient.builder().requestFactory(factory).build();
    }

    static InternalTokenProvider noop() {
        return new InternalTokenProvider("", "", "");
    }

    Optional<String> bearerToken() {
        if (tokenUri.isBlank() || clientId.isBlank() || clientSecret.isBlank()) {
            return Optional.empty();
        }
        Instant now = Instant.now();
        String existing = cachedToken;
        if (existing != null && now.isBefore(expiresAt.minusSeconds(30))) {
            return Optional.of(existing);
        }
        synchronized (this) {
            now = Instant.now();
            if (cachedToken != null && now.isBefore(expiresAt.minusSeconds(30))) {
                return Optional.of(cachedToken);
            }
            MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
            form.add("grant_type", "client_credentials");
            form.add("client_id", clientId);
            form.add("client_secret", clientSecret);
            TokenResponse response = client.post()
                .uri(tokenUri)
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .body(form)
                .retrieve()
                .body(TokenResponse.class);
            if (response == null || response.accessToken() == null || response.accessToken().isBlank()) {
                throw new IllegalStateException("Keycloak returned an empty service token");
            }
            long ttl = response.expiresIn() == null || response.expiresIn() < 60 ? 60 : response.expiresIn();
            cachedToken = response.accessToken();
            expiresAt = Instant.now().plusSeconds(ttl);
            return Optional.of(cachedToken);
        }
    }

    private record TokenResponse(
            @JsonProperty("access_token") String accessToken,
            @JsonProperty("expires_in") Long expiresIn) {}
}
