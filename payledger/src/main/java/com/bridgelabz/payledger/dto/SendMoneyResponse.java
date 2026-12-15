package com.bridgelabz.payledger.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Response returned after executing or idempotently replaying a P2P transfer.
 */
@Schema(description = "P2P wallet transfer execution or idempotent-replay response")
public record SendMoneyResponse(
        @Schema(description = "Updated sender wallet summary and balance snapshot")
        WalletSummaryResponse summary,
        @Schema(description = "Resulting P2P transfer transaction details with saga steps and journal lines")
        WalletTransactionResponse transaction,
        @Schema(description = "True when replayed from an earlier matching Idempotency-Key request", example = "false")
        @JsonProperty("isIdempotentReplay") boolean isIdempotentReplay
) {
}
