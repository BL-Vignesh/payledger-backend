package com.bridgelabz.payledger.security;

import com.nimbusds.jwt.JWTParser;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.BadJwtException;

import java.util.Map;

/**
 * Routes an incoming JWT to the correct realm's JwtDecoder based on the "iss" (issuer) claim.
 *
 * <p>PayLedger has two Keycloak realms:
 * <ul>
 *   <li><b>payledger-customers</b> — wallet users (CUSTOMER, MERCHANT roles)</li>
 *   <li><b>payledger-ops</b>       — internal staff (OPS_AGENT, OPS_SUPERVISOR, RISK_ANALYST, …)</li>
 * </ul>
 *
 * <p>Spring Security's built-in resource-server config supports only one issuer URI.
 * This class peeks at the raw JWT payload (before full validation) to find the issuer,
 * then hands the token to the right single-issuer {@link JwtDecoder} for proper
 * signature + expiry + audience verification.
 *
 * <p><b>Why peek-then-verify is safe:</b> we only read the unverified {@code iss} claim to
 * select a decoder; full cryptographic verification is still done by the delegated decoder.
 */
public class MultiTenantJwtDecoder implements JwtDecoder {

    // key = issuer URI as it appears in the JWT "iss" claim
    private final Map<String, JwtDecoder> decodersByIssuer;

    public MultiTenantJwtDecoder(Map<String, JwtDecoder> decodersByIssuer) {
        this.decodersByIssuer = Map.copyOf(decodersByIssuer);
    }

    @Override
    public Jwt decode(String token) throws JwtException {
        String issuer = extractIssuerUnchecked(token);

        JwtDecoder decoder = decodersByIssuer.get(issuer);
        if (decoder == null) {
            throw new BadJwtException(
                    "Unknown token issuer '%s'. Accepted issuers: %s"
                            .formatted(issuer, decodersByIssuer.keySet())
            );
        }

        // Full validation: signature, expiry, audience — done by the realm-specific decoder
        return decoder.decode(token);
    }

    /**
     * Reads the JWT payload WITHOUT any signature verification, purely to discover the issuer.
     * Uses the Nimbus JOSE library (already on the classpath via spring-security-oauth2-jose).
     */
    private String extractIssuerUnchecked(String token) {
        try {
            String issuer = JWTParser.parse(token).getJWTClaimsSet().getIssuer();
            if (issuer == null || issuer.isBlank()) {
                throw new BadJwtException("JWT is missing the 'iss' claim");
            }
            return issuer;
        } catch (java.text.ParseException e) {
            throw new BadJwtException("Cannot parse JWT to extract issuer: " + e.getMessage());
        }
    }
}
