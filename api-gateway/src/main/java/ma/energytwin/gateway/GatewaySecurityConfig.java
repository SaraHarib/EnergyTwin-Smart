package ma.energytwin.gateway;

import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.convert.converter.Converter;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.config.annotation.web.reactive.EnableWebFluxSecurity;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusReactiveJwtDecoder;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.ReactiveJwtAuthenticationConverterAdapter;
import org.springframework.security.web.server.SecurityWebFilterChain;
import org.springframework.security.web.server.context.NoOpServerSecurityContextRepository;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

@Configuration
@EnableWebFluxSecurity
public class GatewaySecurityConfig {

    @Bean
    public SecurityWebFilterChain securityWebFilterChain(
            ServerHttpSecurity http,
            Converter<Jwt, Mono<AbstractAuthenticationToken>> jwtAuthenticationConverter) {
        return http
            .csrf(ServerHttpSecurity.CsrfSpec::disable)
            .httpBasic(ServerHttpSecurity.HttpBasicSpec::disable)
            .formLogin(ServerHttpSecurity.FormLoginSpec::disable)
            .logout(ServerHttpSecurity.LogoutSpec::disable)
            .securityContextRepository(NoOpServerSecurityContextRepository.getInstance())
            .exceptionHandling(ex -> ex
                .authenticationEntryPoint((exchange, error) -> writeJsonError(
                    exchange, HttpStatus.UNAUTHORIZED, "UNAUTHORIZED",
                    "Authentification requise ou jeton invalide."))
                .accessDeniedHandler((exchange, error) -> writeJsonError(
                    exchange, HttpStatus.FORBIDDEN, "FORBIDDEN",
                    "Droits insuffisants pour cette operation.")))
            .authorizeExchange(exchanges -> exchanges
                .pathMatchers(HttpMethod.GET, "/actuator/health", "/actuator/health/**", "/actuator/info").permitAll()
                .pathMatchers(HttpMethod.POST, "/api/v1/meters").hasRole("ADMIN")
                .pathMatchers(HttpMethod.PATCH, "/api/v1/meters/*/owner").hasRole("ADMIN")
                .pathMatchers(HttpMethod.POST, "/api/v1/meters/*/observations", "/api/v1/meters/*/observations/import")
                    .hasAnyRole("ADMIN", "OPERATOR")
                .pathMatchers(HttpMethod.GET, "/api/v1/meters/**")
                    .hasAnyRole("ADMIN", "OPERATOR", "USER", "INTERNAL_SERVICE")
                .pathMatchers(HttpMethod.POST, "/api/v1/forecasts/requests")
                    .hasAnyRole("ADMIN", "OPERATOR", "USER")
                .pathMatchers(HttpMethod.POST, "/api/v1/forecasts")
                    .hasAnyRole("ADMIN", "OPERATOR")
                .pathMatchers(HttpMethod.GET, "/api/v1/forecasts/**")
                    .hasAnyRole("ADMIN", "OPERATOR", "USER", "INTERNAL_SERVICE")
                .pathMatchers(HttpMethod.POST, "/api/v1/alerts/rules").hasAnyRole("ADMIN", "OPERATOR")
                .pathMatchers(HttpMethod.PUT, "/api/v1/alerts/rules/**").hasAnyRole("ADMIN", "OPERATOR")
                .pathMatchers(HttpMethod.PATCH, "/api/v1/alerts/rules/**").hasAnyRole("ADMIN", "OPERATOR")
                .pathMatchers(HttpMethod.POST, "/api/v1/alerts/evaluate", "/api/v1/alerts/*/acknowledge", "/api/v1/alerts/*/resolve")
                    .hasAnyRole("ADMIN", "OPERATOR")
                .pathMatchers(HttpMethod.GET, "/api/v1/alerts/**")
                    .hasAnyRole("ADMIN", "OPERATOR", "USER", "INTERNAL_SERVICE")
                .anyExchange().authenticated())
            .oauth2ResourceServer(oauth2 -> oauth2
                .authenticationEntryPoint((exchange, error) -> writeJsonError(
                    exchange, HttpStatus.UNAUTHORIZED, "UNAUTHORIZED",
                    "Authentification requise ou jeton invalide."))
                .jwt(jwt -> jwt.jwtAuthenticationConverter(jwtAuthenticationConverter)))
            .build();
    }

    @Bean
    public ReactiveJwtDecoder reactiveJwtDecoder(
            @Value("${energytwin.security.jwk-set-uri}") String jwkSetUri,
            @Value("${energytwin.security.issuer-uri}") String issuerUri) {
        NimbusReactiveJwtDecoder decoder = NimbusReactiveJwtDecoder.withJwkSetUri(jwkSetUri).build();
        decoder.setJwtValidator(JwtValidators.createDefaultWithIssuer(issuerUri));
        return decoder;
    }

    @Bean
    public Converter<Jwt, Mono<AbstractAuthenticationToken>> jwtAuthenticationConverter() {
        JwtAuthenticationConverter delegate = new JwtAuthenticationConverter();
        delegate.setJwtGrantedAuthoritiesConverter(GatewaySecurityConfig::extractRealmRoles);
        return new ReactiveJwtAuthenticationConverterAdapter(delegate);
    }

    static Collection<GrantedAuthority> extractRealmRoles(Jwt jwt) {
        Set<GrantedAuthority> authorities = new LinkedHashSet<>();
        Object realmAccess = jwt.getClaim("realm_access");
        if (realmAccess instanceof Map<?, ?> map) {
            Object roles = map.get("roles");
            if (roles instanceof Collection<?> list) {
                for (Object role : list) {
                    if (role instanceof String name && !name.isBlank()) {
                        authorities.add(new SimpleGrantedAuthority("ROLE_" + name.trim().toUpperCase()));
                    }
                }
            }
        }
        Object flatRoles = jwt.getClaim("roles");
        if (flatRoles instanceof Collection<?> list) {
            for (Object role : list) {
                if (role instanceof String name && !name.isBlank()) {
                    authorities.add(new SimpleGrantedAuthority("ROLE_" + name.trim().toUpperCase()));
                }
            }
        }
        return authorities;
    }

    private static Mono<Void> writeJsonError(
            ServerWebExchange exchange, HttpStatus status, String error, String message) {
        var response = exchange.getResponse();
        response.setStatusCode(status);
        response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
        String body = "{\"status\":" + status.value()
            + ",\"error\":\"" + error + "\",\"message\":\"" + message + "\"}";
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        return response.writeWith(Mono.just(response.bufferFactory().wrap(bytes)));
    }
}
