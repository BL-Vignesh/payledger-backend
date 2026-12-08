package com.bridgelabz.payledger.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

/**
 * Request payload for setting or updating the user's 4-6 digit wallet PIN.
 */
@Schema(description = "Wallet App PIN update payload")
public record SetPinRequest(
        @Schema(description = "4 to 6 digit numeric App PIN", example = "1234")
        @NotBlank(message = "PIN is required")
        @Pattern(regexp = "^[0-9]{4,6}$", message = "PIN must be 4 to 6 digits")
        String pin
) {
}
