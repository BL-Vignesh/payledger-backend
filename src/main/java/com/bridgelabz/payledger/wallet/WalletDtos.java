package com.bridgelabz.payledger.wallet;

import com.bridgelabz.payledger.ledger.LedgerDtos.JournalEntrySummaryDto;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

import java.util.List;

/**
 * DTOs matching {@code payledger-frontend/src/features/wallet/types/wallet.types.ts}.
 */
public final class WalletDtos {

    private WalletDtos() {
    }

    public record WalletLimitsDto(
            long balanceCapPaise,
            long monthlyLoadLimitPaise,
            long monthlyLoadedPaise,
            long p2pDailyLimitPaise,
            long p2pSentTodayPaise,
            int txnCountDailyLimit,
            int txnCountToday,
            boolean p2pAllowed
    ) {
    }

    public record WalletSummaryDto(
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
            WalletLimitsDto limits,
            String updatedAt
    ) {
    }

    public record SagaStepDto(
            String label,
            String state,
            String detail
    ) {
    }

    public record WalletTransactionDto(
            String id,
            String type,
            String direction,
            long amountPaise,
            long feePaise,
            String counterpartyName,
            String note,
            String status,
            String failReasonCode,
            String failReasonMessage,
            String createdAt,
            String idempotencyKey,
            String journalId,
            List<SagaStepDto> steps,
            JournalEntrySummaryDto journal
    ) {
    }

    public record MerchantPayeeDto(
            String id,
            String walletId,
            String name,
            String category,
            int mdrBps,
            String qrPayload
    ) {
    }

    public record TransferRequest(
            String merchantId,
            String recipientId,
            @Min(value = 100, message = "Minimum transfer amount is ₹1 (100 paise)")
            long amountPaise,
            String note,
            String type,
            String pin
    ) {
    }

    public record PayMerchantResponse(
            WalletSummaryDto summary,
            WalletTransactionDto transaction,
            boolean isIdempotentReplay
    ) {
        public PayMerchantResponse(WalletSummaryDto summary, WalletTransactionDto transaction) {
            this(summary, transaction, false);
        }
    }

    public record PinStatusResponse(
            boolean pinSet
    ) {
    }

    public record SetPinRequest(
            @NotBlank(message = "App PIN is required")
            @Pattern(regexp = "^[0-9]{4,6}$", message = "App PIN must be 4 to 6 digits")
            String pin,
            String currentPin
    ) {
    }
}
