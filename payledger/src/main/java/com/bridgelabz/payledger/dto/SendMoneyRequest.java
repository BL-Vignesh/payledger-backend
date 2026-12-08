package com.bridgelabz.payledger.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Request payload for initiating a P2P wallet transfer.
 */
@Schema(description = "P2P wallet transfer request payload")
public record SendMoneyRequest(
        @Schema(description = "Recipient app_user ID, Keycloak subject UUID, or username", example = "3")
        @NotBlank(message = "Recipient is required")
        String recipientId,

        @Schema(description = "Transfer amount in paise (minimum 100 = INR 1)", example = "50000")
        @Min(value = 100, message = "Minimum transfer amount is 100 paise (INR 1)")
        long amountPaise,

        @Schema(description = "Optional payment memo", example = "Dinner split")
        @Size(max = 120, message = "Note cannot exceed 120 characters")
        String note,

        @Schema(description = "Transfer type", example = "P2P", defaultValue = "P2P")
        String type,

        @Schema(description = "Customer 4-6 digit App PIN (default test PIN is 1234 if unset)", example = "1234")
        @Size(max = 12, message = "PIN cannot exceed 12 characters")
        String pin
) {
}
