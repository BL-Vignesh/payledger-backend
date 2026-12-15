package com.bridgelabz.payledger.dto;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Indicates whether the authenticated customer has configured an App PIN.
 */
@Schema(description = "Wallet App PIN status")
public record PinStatusResponse(
        @Schema(description = "True if the user has configured an App PIN", example = "true")
        boolean pinSet
) {
}
