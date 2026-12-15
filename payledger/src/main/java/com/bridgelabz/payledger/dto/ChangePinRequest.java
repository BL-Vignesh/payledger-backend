package com.bridgelabz.payledger.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

/**
 * Request payload for changing an existing Wallet App PIN after email OTP validation.
 */
@Schema(description = "Change Wallet App PIN payload requiring current PIN and email OTP validation")
public record ChangePinRequest(
        @Schema(description = "Current 4 to 6 digit App PIN", example = "1234")
        @NotBlank(message = "Current PIN is required")
        @Pattern(regexp = "^[0-9]{4,6}$", message = "Current PIN must be 4 to 6 digits")
        String currentPin,

        @Schema(description = "New 4 to 6 digit App PIN", example = "5678")
        @NotBlank(message = "New PIN is required")
        @Pattern(regexp = "^[0-9]{4,6}$", message = "New PIN must be 4 to 6 digits")
        String newPin,

        @Schema(description = "6-digit OTP sent to registered email address", example = "482910")
        @NotBlank(message = "Email OTP is required")
        @Pattern(regexp = "^[0-9]{6}$", message = "OTP must be 6 digits")
        String otp,

        @Schema(
                description = "Registered account email address; validated against the profile email when supplied",
                example = "customer@payledger.in",
                nullable = true
        )
        @Email(message = "Enter a valid email address")
        String email
) {
}
