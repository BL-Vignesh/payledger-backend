package com.bridgelabz.payledger.dto;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Active merchant directory entry returned to Pay Merchant QR checkout.
 */
@Schema(description = "Active PayLedger merchant QR payee")
public record MerchantResponse(
        @Schema(description = "Merchant ID", example = "1")
        String id,
        @Schema(description = "Merchant settlement ledger account number", example = "MC10001")
        String walletId,
        @Schema(description = "Merchant business name", example = "Merchant Test")
        String name,
        @Schema(description = "Merchant category", example = "Retail")
        String category,
        @Schema(description = "Merchant discount rate fee in basis points (100 bps = 1%)", example = "150")
        int mdrBps,
        @Schema(description = "Scan-to-pay QR payload", example = "pl://pay/M1003")
        String qrPayload
) {
}
