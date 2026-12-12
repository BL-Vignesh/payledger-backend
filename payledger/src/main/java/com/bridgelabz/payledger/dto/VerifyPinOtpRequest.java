package com.bridgelabz.payledger.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

/**
 * Request payload for pre-verifying a PIN email OTP challenge.
 */
@Schema(description = "Email OTP verification payload for Change PIN or Forgot PIN")
public record VerifyPinOtpRequest(
        @Schema(description = "PIN workflow purpose: CHANGE_PIN or FORGOT_PIN", example = "FORGOT_PIN")
        @NotBlank(message = "Purpose is required (CHANGE_PIN or FORGOT_PIN)")
        String purpose,

        @Schema(description = "6-digit OTP received via email", example = "482910")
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
