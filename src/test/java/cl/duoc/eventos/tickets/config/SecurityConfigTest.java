package cl.duoc.eventos.tickets.config;

import org.junit.jupiter.api.Test;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SecurityConfigTest {

    private final SecurityConfig config = new SecurityConfig();

    private Jwt jwtWithClaim(String name, Object value) {
        return Jwt.withTokenValue("token")
                .header("alg", "none")
                .claim(name, value)
                .build();
    }

    @Test
    void convierteElClaimRolesEnAutoridades() {
        JwtAuthenticationConverter converter =
                config.jwtAuthenticationConverter("roles,extension_consultaRole");

        var auth = converter.convert(jwtWithClaim("roles", List.of("gestor", "consulta")));

        assertEquals(2, auth.getAuthorities().size());
        assertTrue(auth.getAuthorities().contains(new SimpleGrantedAuthority("ROLE_GESTOR")));
        assertTrue(auth.getAuthorities().contains(new SimpleGrantedAuthority("ROLE_CONSULTA")));
    }

    @Test
    void aceptaElClaimPersonalizadoDeB2CComoTexto() {
        JwtAuthenticationConverter converter =
                config.jwtAuthenticationConverter("roles,extension_consultaRole");

        var auth = converter.convert(jwtWithClaim("extension_consultaRole", "consulta"));

        assertEquals(1, auth.getAuthorities().size());
        assertTrue(auth.getAuthorities().contains(new SimpleGrantedAuthority("ROLE_CONSULTA")));
    }

    @Test
    void sinClaimDeRolNoOtorgaAutoridades() {
        JwtAuthenticationConverter converter =
                config.jwtAuthenticationConverter("roles,extension_consultaRole");

        var auth = converter.convert(jwtWithClaim("sub", "alguien"));

        assertTrue(auth.getAuthorities().isEmpty());
    }

    @Test
    void sinConfiguracionDeClavesRechazaTodoToken() {
        JwtDecoder decoder = config.jwtDecoder("", "", "");

        assertThrows(BadJwtException.class, () -> decoder.decode("cualquier.token.jwt"));
    }
}
