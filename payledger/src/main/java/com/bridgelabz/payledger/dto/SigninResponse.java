package com.bridgelabz.payledger.dto;

/**
 * Response payload containing the Keycloak-issued OIDC tokens for an authenticated user.
 */
public record SigninResponse(
        String accessToken,
        String refreshToken,
        String tokenType,
        long expiresIn,
        String realm,
        String username
) {
}
