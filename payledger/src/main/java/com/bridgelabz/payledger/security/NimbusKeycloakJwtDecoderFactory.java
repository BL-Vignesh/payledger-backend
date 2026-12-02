package com.bridgelabz.payledger.security;

import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;

/**
 * Default {@link KeycloakJwtDecoderFactory} that points {@link NimbusJwtDecoder} directly at
 * the realm's OIDC JWKS endpoint so Spring Boot startup does not block when Keycloak is still booting.
 */
public class NimbusKeycloakJwtDecoderFactory implements KeycloakJwtDecoderFactory {

    @Override
    public JwtDecoder createDecoder(String issuer, OAuth2TokenValidator<Jwt> validator) {
        String normalizedIssuer = KeycloakSecurityProperties.normalizeIssuer(issuer);
        String jwkSetUri = normalizedIssuer + "/protocol/openid-connect/certs";
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withJwkSetUri(jwkSetUri).build();
        decoder.setJwtValidator(validator);
        return decoder;
    }
}
