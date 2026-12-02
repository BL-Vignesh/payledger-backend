package com.bridgelabz.payledger.dto;

import java.time.Instant;

/**
 * Response payload returned after updating a user's status (e.g., disabling a user).
 */
public record UserStatusResponse(
        Long id,
        String keycloakUserId,
        String username,
        String realm,
        String role,
        String status,
        boolean keycloakEnabled,
        Instant updatedAt,
        String message
) {
}
