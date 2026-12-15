package com.bridgelabz.payledger.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;

/**
 * Single ledger posting row displayed in a wallet statement with its running balance.
 */
@Schema(description = "Wallet statement entry row with running balance")
public record StatementEntryResponse(
        @Schema(description = "Posting ID", example = "45")
        Long postingId,
        @Schema(description = "Journal code", example = "JE-200025")
        String journalId,
        @Schema(description = "Posting timestamp (UTC)")
        Instant postedAt,
        @Schema(description = "Journal type (TOPUP, P2P_TRANSFER, MERCHANT_PAYMENT, etc.)", example = "P2P_TRANSFER")
        String type,
        @Schema(description = "CREDIT or DEBIT relative to caller's wallet", example = "DEBIT")
        String direction,
        @Schema(description = "Amount in paise", example = "50000")
        long amountPaise,
        @Schema(description = "Running wallet ledger balance after this posting in paise", example = "620800")
        long balanceAfterPaise,
        @Schema(description = "Counterparty or source display label", example = "Merchant Test")
        String counterpartyName,
        @Schema(description = "Reference ID", example = "25")
        String referenceId,
        @Schema(description = "Entry memo or note", example = "Dinner split")
        String memo
) {
}
