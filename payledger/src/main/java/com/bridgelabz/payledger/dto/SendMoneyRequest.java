package com.bridgelabz.payledger.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;

/**
 * Request payload for initiating a P2P or Merchant QR wallet transfer.
 */
@Schema(description = "P2P or Merchant QR wallet transfer request payload")
public record SendMoneyRequest(
        @Schema(description = "Merchant ID (required when type is MERCHANT)", example = "1")
        String merchantId,

        @Schema(description = "Recipient app_user ID, Keycloak subject UUID, or username (required when type is P2P)", example = "3")
        String recipientId,

        @Schema(description = "Transfer amount in paise (minimum 100 = INR 1)", example = "50000")
        @Min(value = 100, message = "Minimum transfer amount is 100 paise (INR 1)")
        long amountPaise,

        @Schema(description = "Optional payment memo", example = "Dinner split")
        @Size(max = 120, message = "Note cannot exceed 120 characters")
        String note,

        @Schema(description = "Transfer type (P2P or MERCHANT)", example = "P2P", defaultValue = "P2P")
        String type,

        @Schema(description = "Customer 4-6 digit App PIN required to confirm transfer", example = "5678")
        @Size(max = 12, message = "PIN cannot exceed 12 characters")
        String pin
) {
    public SendMoneyRequest(String recipientId, long amountPaise, String note, String type, String pin) {
        this(null, recipientId, amountPaise, note, type, pin);
    }
}
