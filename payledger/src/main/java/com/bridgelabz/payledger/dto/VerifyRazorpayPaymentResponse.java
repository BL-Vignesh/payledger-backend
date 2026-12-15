package com.bridgelabz.payledger.dto;

/**
 * Result of verifying a Razorpay payment and posting the TOPUP journal to the ledger.
 */
public record VerifyRazorpayPaymentResponse(
        Long paymentIntentId,
        String orderId,
        String paymentId,
        String status,
        String journalId,
        boolean idempotentReplay,
        WalletSummaryResponse summary,
        WalletTransactionResponse transaction
) {
}
