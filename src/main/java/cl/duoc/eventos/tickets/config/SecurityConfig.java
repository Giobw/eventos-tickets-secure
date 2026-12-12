package cl.duoc.eventos.tickets.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtDecoders;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.SupplierJwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.web.SecurityFilterChain;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Seguridad del backend: servidor de recursos OAuth2 que exige un token JWT válido (emitido por Azure AD)
 * en todas las llamadas a /api/**. Solo /actuator/health es público (lo usa el pipeline).
 *
 * Además de validar el token (firma, vigencia, emisor y audiencia), se autoriza por rol. Los roles son App roles
 * de Azure AD y llegan en el claim "roles" del token:
 *  - DESCARGA : solo puede usar los endpoints de descarga de tickets.
 *  - GESTOR   : puede usar el resto de los endpoints.
 */
@Configuration
@EnableWebSecurity
public class SecurityConfig {

    public static final String ROLE_GESTOR = "GESTOR";
    public static final String ROLE_DESCARGA = "DESCARGA";

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http,
                                                   JwtAuthenticationConverter jwtAuthenticationConverter)
            throws Exception {
        http
                .csrf(csrf -> csrf.disable()) // API sin sesión ni cookies: autenticación solo por Bearer token
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> {
                    // Health sin token: lo usa el pipeline para verificar el despliegue
                    auth.requestMatchers("/actuator/health", "/actuator/health/**").permitAll();
                    // /error: Spring redirige aquí los errores de los controladores (400, 500...). Si se bloquea,
                    // el cliente ve un 403 vacío en vez del error real.
                    auth.requestMatchers("/error").permitAll();
                    // Rol DESCARGA: únicamente los endpoints de descarga de tickets.
                    auth.requestMatchers(HttpMethod.GET,
                            "/api/tickets/*/download",
                            "/api/tickets/user/*/download",
                            "/api/tickets/event/*/download").hasRole(ROLE_DESCARGA);
                    // Rol GESTOR: el resto de los endpoints (generar, subir, consultar, modificar, eliminar,
                    // estadísticas y colas).
                    auth.requestMatchers("/api/**").hasRole(ROLE_GESTOR);
                    auth.anyRequest().denyAll();
                })
                .oauth2ResourceServer(oauth -> oauth
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(jwtAuthenticationConverter)));
        return http.build();
    }

    /**
     * Decodificador de JWT. Verifica la firma con las claves públicas de Azure AD, la vigencia, el emisor (issuer)
     * y, si se configura, la audiencia (audience).
     * - Si hay jwk-set-uri, usa esas claves; si no, las descubre desde el issuer (issuer + /.well-known/openid-configuration),
     *   de forma perezosa (la primera llamada), así la app arranca aunque Azure no responda en ese momento.
     * - Si no hay ni jwk-set-uri ni issuer, rechaza todos los tokens (seguro por defecto).
     */
    @Bean
    public JwtDecoder jwtDecoder(@Value("${app.security.jwk-set-uri:}") String jwkSetUri,
                                 @Value("${app.security.issuer:}") String issuer,
                                 @Value("${app.security.audience:}") String audience) {
        boolean hasJwks = jwkSetUri != null && !jwkSetUri.isBlank();
        boolean hasIssuer = issuer != null && !issuer.isBlank();
        if (!hasJwks && !hasIssuer) {
            return token -> {
                throw new BadJwtException("Validación de JWT no configurada (variables JWT_ISSUER / JWT_JWK_SET_URI)");
            };
        }
        return new SupplierJwtDecoder(() -> {
            NimbusJwtDecoder decoder = hasJwks
                    ? NimbusJwtDecoder.withJwkSetUri(jwkSetUri).build()
                    : JwtDecoders.fromIssuerLocation(issuer);
            decoder.setJwtValidator(buildValidator(issuer, audience));
            return decoder;
        });
    }

    private static OAuth2TokenValidator<Jwt> buildValidator(String issuer, String audience) {
        List<OAuth2TokenValidator<Jwt>> validators = new ArrayList<>();
        validators.add(new JwtTimestampValidator());
        if (issuer != null && !issuer.isBlank()) {
            validators.add(new JwtIssuerValidator(issuer));
        }
        if (audience != null && !audience.isBlank()) {
            List<String> accepted = Arrays.stream(audience.split(","))
                    .map(String::trim).filter(x -> !x.isEmpty()).toList();
            validators.add(new JwtClaimValidator<List<String>>("aud",
                    aud -> aud != null && aud.stream().anyMatch(accepted::contains)));
        }
        return new DelegatingOAuth2TokenValidator<>(validators);
    }

    /** Convierte los claims de rol del token (por ejemplo "roles" o "extension_consultaRole") en autoridades ROLE_*. */
    @Bean
    public JwtAuthenticationConverter jwtAuthenticationConverter(
            @Value("${app.security.role-claims:roles}") String roleClaims) {
        List<String> claimNames = Arrays.stream(roleClaims.split(","))
                .map(String::trim).filter(s -> !s.isEmpty()).toList();

        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(jwt -> {
            Set<GrantedAuthority> authorities = new LinkedHashSet<>();
            for (String claim : claimNames) {
                Object value = jwt.getClaim(claim);
                if (value instanceof Collection<?> values) {
                    values.forEach(v -> addRole(authorities, String.valueOf(v)));
                } else if (value instanceof String text) {
                    for (String part : text.split("[ ,]+")) {
                        addRole(authorities, part);
                    }
                }
            }
            return authorities;
        });
        return converter;
    }

    private static void addRole(Set<GrantedAuthority> authorities, String raw) {
        if (raw != null && !raw.isBlank()) {
            authorities.add(new SimpleGrantedAuthority("ROLE_" + raw.trim().toUpperCase(Locale.ROOT)));
        }
    }
}
