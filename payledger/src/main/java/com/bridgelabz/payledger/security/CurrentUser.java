package com.bridgelabz.payledger.security;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import java.util.List;

/**
 * Projection of the currently authenticated Keycloak principal.
 */
public record CurrentUser(
        String subject,
        String username,
        String email,
        String issuer,
        KeycloakRealm realm,
        List<String> roles
) {

    public static CurrentUser from(Authentication authentication, KeycloakSecurityProperties properties) {
        if (!(authentication instanceof JwtAuthenticationToken jwtAuth)) {
            throw new IllegalStateException("Expected JwtAuthenticationToken in SecurityContext");
        }
        Jwt jwt = jwtAuth.getToken();
        String issuer = KeycloakSecurityProperties.normalizeIssuer(jwt.getClaimAsString("iss"));
        KeycloakRealm realm = properties.customerIssuer().equals(issuer)
                ? KeycloakRealm.CUSTOMER
                : KeycloakRealm.STAFF;

        List<String> roles = jwtAuth.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .filter(a -> a.startsWith("ROLE_"))
                .map(a -> a.substring("ROLE_".length()))
                .sorted()
                .toList();

        String subject = jwt.getSubject();
        if (subject == null || subject.isBlank()) {
            subject = jwt.getClaimAsString("preferred_username");
        }
        return new CurrentUser(
                subject != null ? subject : "",
                jwt.getClaimAsString("preferred_username"),
                jwt.getClaimAsString("email"),
                issuer,
                realm,
                roles
        );
    }
}