package com.bridgelabz.payledger.wallet.repository;

import com.bridgelabz.payledger.wallet.WalletDtos.MerchantPayeeDto;
import com.bridgelabz.payledger.wallet.WalletDtos.WalletTransactionDto;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface WalletRepository {

    AccountSnapshotRow findUserWalletSnapshot(Long userId);

    TierRow findTierByCode(String tierCode);

    long sumActiveHolds(long accountId);

    long sumMonthlyCapturedTopups(Long userId);

    long sumP2pSentToday(long accountId);

    int countTransfersToday(long accountId);

    long findUserWalletAccountId(Long userId);

    List<WalletTransactionDto> findRecentTransactions(long walletAccountId, Long userId, int limit);

    List<MerchantPayeeDto> findActiveMerchants();

    Optional<MerchantAccountRow> findActiveMerchantById(long merchantId);

    long findPlatformFeeAccountId();

    Optional<String> findIdempotencyResponse(String scope, UUID idempotencyKey);

    void saveIdempotencyResponse(String scope, UUID idempotencyKey, String endpoint,
                                 String requestHash, int responseCode, String responseBodyJson);

    TransferPostResult executeMerchantTransfer(
            long fromAccountId,
            long toAccountId,
            long feeAccountId,
            long amountPaise,
            long feePaise,
            UUID idempotencyKey,
            long initiatedByUserId,
            String note
    );

    Optional<Long> findActiveUserIdByIdentifier(String identifier);

    TransferPostResult executeP2pTransfer(
            long fromAccountId,
            long toAccountId,
            long amountPaise,
            UUID idempotencyKey,
            long initiatedByUserId,
            String note
    );

    record MerchantAccountRow(
            long merchantId,
            String name,
            int mdrBps,
            long accountId,
            String accountNo
    ) {
    }

    record TransferPostResult(
            long transferId,
            long transferNo,
            long journalId,
            long journalNo,
            String createdAt
    ) {
    }

    record AccountSnapshotRow(
            long id,
            String accountNo,
            String status,
            long balance,
            String updatedAt
    ) {
    }

    record TierRow(
            String code,
            String name,
            long balanceCap,
            long monthlyLoadLimit,
            long p2pDailyLimit,
            int txnCountDaily,
            boolean p2pAllowed
    ) {
    }
}
