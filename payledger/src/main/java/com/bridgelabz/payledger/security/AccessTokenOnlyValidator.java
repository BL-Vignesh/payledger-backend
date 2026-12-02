package com.bridgelabz.payledger.security;

import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;

/**
 * Rejects OIDC ID tokens presented as API Bearer access tokens.
 * <p>
 * Keycloak ID tokens carry {@code typ=ID} (and typically {@code at_hash} / {@code nonce}
 * without an OAuth {@code scope} claim), whereas Keycloak access tokens carry {@code typ=Bearer}
 * and OAuth scopes.
 */
public class AccessTokenOnlyValidator implements OAuth2TokenValidator<Jwt> {

    private static final OAuth2Error ID_TOKEN_REJECTED = new OAuth2Error(
            "invalid_token",
            "ID tokens cannot be used as API access tokens",
            null
    );

    @Override
    public OAuth2TokenValidatorResult validate(Jwt jwt) {
        String tokenType = jwt.getClaimAsString("typ");
        if (tokenType != null) {
            if (!"Bearer".equalsIgnoreCase(tokenType)) {
                return OAuth2TokenValidatorResult.failure(ID_TOKEN_REJECTED);
            }
        } else {
            // If typ is omitted, reject tokens carrying ID-token markers or lacking OAuth scope.
            boolean hasIdTokenMarkers = jwt.hasClaim("at_hash") || jwt.hasClaim("c_hash") || jwt.hasClaim("s_hash");
            boolean hasScope = jwt.hasClaim("scope") || jwt.hasClaim("scp");
            if (hasIdTokenMarkers || !hasScope) {
                return OAuth2TokenValidatorResult.failure(ID_TOKEN_REJECTED);
            }
        }

        if (jwt.hasClaim("at_hash")) {
            return OAuth2TokenValidatorResult.failure(ID_TOKEN_REJECTED);
        }

        return OAuth2TokenValidatorResult.success();
    }
}
