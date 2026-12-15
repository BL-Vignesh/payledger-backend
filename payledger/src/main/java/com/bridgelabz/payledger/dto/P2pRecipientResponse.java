package com.bridgelabz.payledger.dto;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Eligible recipient entry returned to the Send Money recipient selector.
 */
@Schema(description = "Eligible P2P recipient wallet summary")
public record P2pRecipientResponse(
        @Schema(description = "Recipient app_user ID", example = "3")
        String id,
        @Schema(description = "Recipient wallet account number", example = "AC10003")
        String walletId,
        @Schema(description = "Recipient display name", example = "Merchant Test")
        String name,
        @Schema(description = "Masked recipient mobile number", example = "98•••••210")
        String maskedMobile,
        @Schema(description = "Recipient KYC tier code", example = "FULL")
        String tier,
        @Schema(description = "Whether the sender has previously paid this recipient", example = "true")
        boolean isRecentContact
) {
}
