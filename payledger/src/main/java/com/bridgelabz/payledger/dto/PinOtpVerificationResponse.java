package com.bridgelabz.payledger.dto;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Email OTP validation confirmation for Change PIN or Forgot PIN flows.
 */
@Schema(description = "Email OTP verification result for PIN workflows")
public record PinOtpVerificationResponse(
        @Schema(description = "True when the email OTP is valid", example = "true")
        boolean verified,

        @Schema(description = "Validated PIN workflow purpose", example = "FORGOT_PIN")
        String purpose,

        @Schema(description = "Masked recipient email address", example = "cu***@payledger.in")
        String maskedEmail,

        @Schema(description = "UTC verification timestamp", example = "2026-12-12T06:00:00Z")
        String verifiedAt,

        @Schema(description = "UTC expiration timestamp for completing PIN update", example = "2026-12-12T06:05:00Z")
        String expiresAt
) {
}
