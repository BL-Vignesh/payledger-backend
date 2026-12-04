package com.bridgelabz.payledger.dto;

/**
 * Response payload returned by {@code POST /api/v1/wallet/topup}, matching the frontend wallet contract.
 */
public record WalletTopupResponse(
        WalletSummaryResponse summary,
        WalletTransactionResponse transaction
) {
}
