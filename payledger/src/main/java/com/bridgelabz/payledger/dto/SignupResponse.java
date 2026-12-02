package com.bridgelabz.payledger.dto;

/**
 * Response payload returned after registering the user in Keycloak and PostgreSQL {@code app_user}.
 */
public record SignupResponse(
        Long id,
        String keycloakUserId,
        String username,
        String name,
        String email,
        String mobile,
        String tierCode,
        String kycStatus,
        String status,
        String realm,
        String role
) {
}
