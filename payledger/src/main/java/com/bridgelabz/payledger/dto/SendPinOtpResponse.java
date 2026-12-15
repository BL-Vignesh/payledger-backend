package com.bridgelabz.payledger.dto;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Response returned after dispatching a PIN verification OTP email.
 */
@Schema(description = "Email OTP dispatch metadata for Change PIN or Forgot PIN")
public record SendPinOtpResponse(
        @Schema(description = "PIN workflow purpose", example = "CHANGE_PIN")
        String purpose,

        @Schema(description = "Masked recipient email address", example = "cu***@payledger.in")
        String maskedEmail,

        @Schema(description = "OTP validity period in seconds", example = "300")
        int expiresInSeconds,

        @Schema(description = "OTP code returned only when app.mail.expose-test-otp=true", example = "482910", nullable = true)
        String testOtpCode
) {
}
