package com.bridgelabz.payledger.dto;

import java.time.Instant;

/**
 * Wallet balance, tier, and limit summary matching the PayLedger wallet contract.
 */
public record WalletSummaryResponse(
        String walletId,
        String accountCode,
        String ownerName,
        String maskedMobile,
        String currency,
        String tier,
        String tierLabel,
        String status,
        String kycStatus,
        long availableBalancePaise,
        long ledgerBalancePaise,
        long heldAmountPaise,
        WalletLimitsResponse limits,
        Instant updatedAt
) {
    public record WalletLimitsResponse(
            long balanceCapPaise,
            long monthlyLoadLimitPaise,
            long monthlyLoadedPaise,
            long p2pDailyLimitPaise,
            long p2pSentTodayPaise,
            int txnCountDailyLimit,
            long txnCountToday,
            boolean p2pAllowed
    ) {
    }
}
