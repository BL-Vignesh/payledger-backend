package com.bridgelabz.payledger.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Email;

/**
 * Request payload for requesting a PIN change/reset email verification OTP.
 */
@Schema(description = "Email confirmation payload for PIN OTP delivery")
public record PinMailOtpRequest(
        @Schema(
                description = "Registered account email address; validated against the profile email when supplied",
                example = "customer@payledger.in",
                nullable = true
        )
        @Email(message = "Enter a valid email address")
        String email
) {
}
