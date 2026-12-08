package com.bridgelabz.payledger.security;

import org.springframework.core.convert.converter.Converter;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Converts a Keycloak JWT into a Spring Security {@link AbstractAuthenticationToken}.
 *
 * <h3>Why this converter is needed</h3>
 * Spring Security's default JWT converter looks for roles in the {@code scope} claim.
 * Keycloak puts realm roles inside {@code realm_access.roles}, for example:
 * <pre>
 * {
 *   "realm_access": {
 *     "roles": ["CUSTOMER", "offline_access", "uma_authorization"]
 *   }
 * }
 * </pre>
 * This converter reads that claim and maps each role to a {@link GrantedAuthority}
 * prefixed with {@code ROLE_}, so Spring's {@code hasRole("CUSTOMER")} checks work normally.
 *
 * <h3>Roles vs Scopes — what's the difference?</h3>
 * <ul>
 *   <li><b>Scope</b> — what a client <em>application</em> is allowed to do (e.g. {@code wallet:read}).
 *       Granted to the app, not the user. Used for OAuth2 API authorization between services.</li>
 *   <li><b>Role</b>  — what a <em>user</em> is allowed to do (e.g. {@code CUSTOMER}, {@code OPS_AGENT}).
 *       Assigned to the person. Used for access control inside the application.</li>
 * </ul>
 * PayLedger uses <b>roles</b> for endpoint security (SRS §3 permission matrix).
 *
 * <h3>Standard Keycloak roles filtered out</h3>
 * Keycloak adds system roles ({@code offline_access}, {@code uma_authorization},
 * {@code default-roles-*}) to every user. These are stripped so they don't appear
 * as business roles inside the application.
 */
@Component
public class KeycloakRoleConverter implements Converter<Jwt, AbstractAuthenticationToken> {

    private static final List<String> KEYCLOAK_SYSTEM_ROLES =
            List.of("offline_access", "uma_authorization");

    @Override
    public AbstractAuthenticationToken convert(Jwt jwt) {
        Collection<GrantedAuthority> authorities = extractRealmRoles(jwt);
        // The principal name defaults to "sub" (Keycloak user UUID).
        // We override it with "preferred_username" so logs and audit entries are readable.
        String principalName = jwt.hasClaim("preferred_username")
                ? jwt.getClaimAsString("preferred_username")
                : jwt.getSubject();

        return new JwtAuthenticationToken(jwt, authorities, principalName);
    }

    /**
     * Reads {@code realm_access.roles} from the JWT payload and maps each
     * business role to a {@code ROLE_<NAME>} Spring {@link GrantedAuthority}.
     */
    @SuppressWarnings("unchecked")
    private Collection<GrantedAuthority> extractRealmRoles(Jwt jwt) {
        Map<String, Object> realmAccess = jwt.getClaim("realm_access");
        if (realmAccess == null || !realmAccess.containsKey("roles")) {
            return Collections.emptyList();
        }

        List<String> roles = (List<String>) realmAccess.get("roles");
        return roles.stream()
                .filter(role -> !KEYCLOAK_SYSTEM_ROLES.contains(role))
                .filter(role -> !role.startsWith("default-roles-"))
                .map(role -> new SimpleGrantedAuthority("ROLE_" + role))
                .collect(Collectors.toUnmodifiableList());
    }
}
