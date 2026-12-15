package com.bridgelabz.payledger.security;

import org.springframework.core.convert.converter.Converter;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * Converts a validated Keycloak {@link Jwt} into a {@link JwtAuthenticationToken}
 * carrying:
 * <ul>
 *     <li>Realm isolation authority ({@code REALM_CUSTOMER} or {@code REALM_STAFF}) derived from the trusted {@code iss}</li>
 *     <li>Keycloak {@code realm_access.roles} mapped with the {@code ROLE_} prefix</li>
 *     <li>Standard OAuth2 scope authorities ({@code SCOPE_*})</li>
 * </ul>
 */
public class KeycloakJwtAuthenticationConverter implements Converter<Jwt, AbstractAuthenticationToken> {

    private final KeycloakSecurityProperties properties;
    private final JwtGrantedAuthoritiesConverter scopeConverter = new JwtGrantedAuthoritiesConverter();

    public KeycloakJwtAuthenticationConverter(KeycloakSecurityProperties properties) {
        this.properties = properties;
    }

    @Override
    public AbstractAuthenticationToken convert(Jwt jwt) {
        KeycloakRealm realm = resolveTrustedRealm(jwt);

        Set<GrantedAuthority> authorities = new LinkedHashSet<>();
        Collection<GrantedAuthority> scopeAuthorities = scopeConverter.convert(jwt);
        if (scopeAuthorities != null) {
            authorities.addAll(scopeAuthorities);
        }

        authorities.add(new SimpleGrantedAuthority(realm.authority()));
        extractRealmRoles(jwt, authorities);

        // Preserve immutable Keycloak 'sub' as principal name for maker-checker and audit checks.
        String principalName = jwt.getSubject() != null ? jwt.getSubject() : jwt.getClaimAsString("preferred_username");
        return new JwtAuthenticationToken(jwt, authorities, principalName);
    }

    private KeycloakRealm resolveTrustedRealm(Jwt jwt) {
        String issuer = KeycloakSecurityProperties.normalizeIssuer(jwt.getClaimAsString("iss"));
        if (properties.customerIssuer().equals(issuer)) {
            return KeycloakRealm.CUSTOMER;
        }
        if (properties.staffIssuer().equals(issuer)) {
            return KeycloakRealm.STAFF;
        }
        throw new InvalidBearerTokenException("Untrusted token issuer");
    }

    private static void extractRealmRoles(Jwt jwt, Set<GrantedAuthority> authorities) {
        Object realmAccessClaim = jwt.getClaims().get("realm_access");
        if (!(realmAccessClaim instanceof Map<?, ?> realmAccess)) {
            return;
        }
        Object rolesClaim = realmAccess.get("roles");
        if (!(rolesClaim instanceof Collection<?> roles)) {
            return;
        }
        for (Object roleObj : roles) {
            if (roleObj instanceof String role && !role.isBlank()) {
                String trimmed = role.trim();
                String authority = trimmed.startsWith("ROLE_") ? trimmed : "ROLE_" + trimmed;
                authorities.add(new SimpleGrantedAuthority(authority));
            }
        }
    }
}
