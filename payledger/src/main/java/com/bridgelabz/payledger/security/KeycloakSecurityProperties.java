package com.bridgelabz.payledger.security;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Configuration properties for multi-realm Keycloak JWT validation and
 * server-side Keycloak Admin API integration.
 */
@Validated
@ConfigurationProperties(prefix = "app.security.keycloak")
public record KeycloakSecurityProperties(
        @NotBlank String customerIssuer,
        @NotBlank String staffIssuer,
        @NotBlank String audience,
        @Valid AdminClientProperties admin
) {

    public KeycloakSecurityProperties {
        customerIssuer = normalizeIssuer(customerIssuer);
        staffIssuer = normalizeIssuer(staffIssuer);
        if (audience != null) {
            audience = audience.trim();
        }
        if (admin == null) {
            admin = new AdminClientProperties("", "", "", "", "");
        }
    }

    /**
     * Normalizes an issuer URI by stripping trailing slashes so allowlist
     * comparisons remain deterministic.
     */
    public static String normalizeIssuer(String issuer) {
        if (issuer == null) {
            return null;
        }
        String trimmed = issuer.trim();
        while (trimmed.endsWith("/")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        return trimmed;
    }

    /**
     * Backend-only confidential service client configuration for Keycloak Admin & Token APIs.
     */
    public record AdminClientProperties(
            String serverUrl,
            String customerRealm,
            String staffRealm,
            String clientId,
            String clientSecret
    ) {
    }
}
