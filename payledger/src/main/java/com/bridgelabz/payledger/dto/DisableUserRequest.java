package com.bridgelabz.payledger.dto;

import jakarta.validation.constraints.Pattern;

/**
 * Optional request payload for disabling a PayLedger user ({@code FROZEN} or {@code CLOSED}).
 */
public record DisableUserRequest(
        @Pattern(
                regexp = "^(FROZEN|CLOSED)?$",
                flags = Pattern.Flag.CASE_INSENSITIVE,
                message = "Status must be FROZEN or CLOSED"
        )
        String status
) {
}
