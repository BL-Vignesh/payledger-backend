package com.bridgelabz.payledger.security;

import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;

/**
 * Factory for creating {@link JwtDecoder} instances per trusted Keycloak issuer.
 * Abstracted to allow deterministic RSA JWK keys in integration tests without requiring
 * a live Keycloak HTTP server.
 */
@FunctionalInterface
public interface KeycloakJwtDecoderFactory {

    JwtDecoder createDecoder(String issuer, OAuth2TokenValidator<Jwt> validator);
}
