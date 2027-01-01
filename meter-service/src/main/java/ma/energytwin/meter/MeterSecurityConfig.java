package ma.energytwin.meter;

import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.web.SecurityFilterChain;

@Configuration
@EnableWebSecurity
public class MeterSecurityConfig {

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        return http
            .csrf(AbstractHttpConfigurer::disable)
            .httpBasic(AbstractHttpConfigurer::disable)
            .formLogin(AbstractHttpConfigurer::disable)
            .logout(AbstractHttpConfigurer::disable)
            .sessionManagement(sm -> sm.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .exceptionHandling(ex -> ex
                .authenticationEntryPoint((req, res, err) -> writeJsonError(
                    res, HttpStatus.UNAUTHORIZED, "UNAUTHORIZED",
                    "Authentification requise ou jeton invalide."))
                .accessDeniedHandler((req, res, err) -> writeJsonError(
                    res, HttpStatus.FORBIDDEN, "FORBIDDEN",
                    "Droits insuffisants pour cette operation.")))
            .authorizeHttpRequests(auth -> auth
                .requestMatchers(HttpMethod.GET, "/actuator/health", "/actuator/health/**", "/actuator/info").permitAll()
                .requestMatchers(HttpMethod.POST, "/api/v1/meters").hasRole("ADMIN")
                .requestMatchers(HttpMethod.PATCH, "/api/v1/meters/*/owner").hasRole("ADMIN")
                .requestMatchers(HttpMethod.POST, "/api/v1/meters/*/observations", "/api/v1/meters/*/observations/import")
                    .hasAnyRole("ADMIN", "OPERATOR")
                .requestMatchers(HttpMethod.GET, "/api/v1/meters/**")
                    .hasAnyRole("ADMIN", "OPERATOR", "USER", "INTERNAL_SERVICE")
                .anyRequest().authenticated())
            .oauth2ResourceServer(oauth2 -> oauth2
                .authenticationEntryPoint((req, res, err) -> writeJsonError(
                    res, HttpStatus.UNAUTHORIZED, "UNAUTHORIZED",
                    "Authentification requise ou jeton invalide."))
                .jwt(jwt -> jwt.jwtAuthenticationConverter(jwtAuthenticationConverter())))
            .build();
    }

    @Bean
    public JwtDecoder jwtDecoder(
            @Value("${energytwin.security.jwk-set-uri}") String jwkSetUri,
            @Value("${energytwin.security.issuer-uri}") String issuerUri) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withJwkSetUri(jwkSetUri).build();
        decoder.setJwtValidator(JwtValidators.createDefaultWithIssuer(issuerUri));
        return decoder;
    }

    @Bean
    public JwtAuthenticationConverter jwtAuthenticationConverter() {
        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(MeterSecurityConfig::extractRealmRoles);
        return converter;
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

    /** Returns the user's subject when caller is strictly scoped as USER (not ADMIN/OPERATOR/INTERNAL_SERVICE). */
    static Optional<String> restrictedUserSubject() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated()) {
            return Optional.empty();
        }
        boolean privileged = auth.getAuthorities().stream()
            .map(GrantedAuthority::getAuthority)
            .anyMatch(role -> "ROLE_ADMIN".equals(role)
                || "ROLE_OPERATOR".equals(role)
                || "ROLE_INTERNAL_SERVICE".equals(role));
        if (privileged) {
            return Optional.empty();
        }
        boolean isUser = auth.getAuthorities().stream()
            .map(GrantedAuthority::getAuthority)
            .anyMatch("ROLE_USER"::equals);
        if (!isUser) {
            return Optional.empty();
        }
        if (auth.getPrincipal() instanceof Jwt jwt && jwt.getSubject() != null && !jwt.getSubject().isBlank()) {
            return Optional.of(jwt.getSubject());
        }
        String name = auth.getName();
        return (name != null && !name.isBlank()) ? Optional.of(name) : Optional.empty();
    }

    private static void writeJsonError(
            jakarta.servlet.http.HttpServletResponse response,
            HttpStatus status,
            String error,
            String message) throws java.io.IOException {
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.getWriter().write("{\"status\":" + status.value()
            + ",\"error\":\"" + error + "\",\"message\":\"" + message + "\"}");
    }
}
