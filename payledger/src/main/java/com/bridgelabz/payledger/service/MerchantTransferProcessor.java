package com.bridgelabz.payledger.service;

import com.bridgelabz.payledger.dto.SendMoneyRequest;
import com.bridgelabz.payledger.dto.SendMoneyResponse;
import com.bridgelabz.payledger.dto.WalletSummaryResponse;
import com.bridgelabz.payledger.entity.Account;
import com.bridgelabz.payledger.entity.AppUser;
import com.bridgelabz.payledger.entity.Merchant;
import com.bridgelabz.payledger.entity.SagaStepLog;
import com.bridgelabz.payledger.entity.Transfer;
import com.bridgelabz.payledger.repository.AccountRepository;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * {@link TransferProcessor} handling Merchant QR payments with MDR fee split into {@code PLT-4100}.
 */
@Component
public class MerchantTransferProcessor implements TransferProcessor {

    private static final String PLATFORM_FEE_INCOME_ACCOUNT_NO = "PLT-4100";

    private final WalletAccountService walletAccountService;
    private final MerchantDirectoryService merchantDirectoryService;
    private final TransferSagaExecutor sagaExecutor;
    private final AccountRepository accountRepository;

    public MerchantTransferProcessor(
            WalletAccountService walletAccountService,
            MerchantDirectoryService merchantDirectoryService,
            TransferSagaExecutor sagaExecutor,
            AccountRepository accountRepository
    ) {
        this.walletAccountService = walletAccountService;
        this.merchantDirectoryService = merchantDirectoryService;
        this.sagaExecutor = sagaExecutor;
        this.accountRepository = accountRepository;
    }

    @Override
    public String type() {
        return "MERCHANT";
    }

    @Override
    public SendMoneyResponse process(AppUser sender, Account senderWallet, UUID idempotencyKey, SendMoneyRequest request) {
        MerchantDirectoryService.ActiveMerchantTarget target =
                merchantDirectoryService.resolveActiveMerchant(request.merchantId());
        Merchant merchant = target.merchant();
        Account merchantAccount = target.settlementAccount();

        Optional<SendMoneyResponse> replay = sagaExecutor.findIdempotentReplay(
                sender, senderWallet, idempotencyKey, merchantAccount.getId(), request.amountPaise());
        if (replay.isPresent()) {
            return replay.get();
        }

        long amountPaise = request.amountPaise();
        WalletSummaryResponse summaryBefore = walletAccountService.buildWalletSummary(sender, senderWallet);
        if (amountPaise > summaryBefore.availableBalancePaise()) {
            throw new IllegalArgumentException("Insufficient available balance");
        }
        if (summaryBefore.limits().txnCountToday() >= summaryBefore.limits().txnCountDailyLimit()) {
            throw new IllegalArgumentException("Daily transaction count limit exceeded");
        }

        int mdrBps = merchant.getMdrBps() != null ? merchant.getMdrBps() : 0;
        long feePaise = Math.round((amountPaise * (double) mdrBps) / 10_000.0);
        long netMerchantPaise = amountPaise - feePaise;

        String cleanNote = StringUtils.hasText(request.note()) ? request.note().trim() : null;
        List<SagaStepLog> stepLogs = new ArrayList<>(5);

        TransferSagaExecutor.InitiatedTransfer initiated = sagaExecutor.initiateAndReserveHold(
                "MERCHANT", "MERCHANT_PAYMENT", senderWallet, merchantAccount.getId(),
                amountPaise, feePaise, cleanNote, idempotencyKey, sender.getId(), stepLogs
        );
        Transfer transfer = initiated.transfer();

        transfer.setFraudScore(0);
        transfer.setSagaStep("SCORE");
        sagaExecutor.recordSagaStep(stepLogs, transfer.getId(), "SCORE", "OK", "Merchant QR payment cleared");

        List<TransferSagaExecutor.PostingLine> lines = new ArrayList<>(3);
        lines.add(new TransferSagaExecutor.PostingLine(senderWallet, "DEBIT", amountPaise));
        lines.add(new TransferSagaExecutor.PostingLine(merchantAccount, "CREDIT", netMerchantPaise));

        List<Account> involvedAccounts = new ArrayList<>(3);
        involvedAccounts.add(merchantAccount);
        if (feePaise > 0) {
            Account feeAccount = accountRepository.findByAccountNo(PLATFORM_FEE_INCOME_ACCOUNT_NO)
                    .orElseThrow(() -> new IllegalStateException("Platform account PLT-4100 not initialized"));
            lines.add(new TransferSagaExecutor.PostingLine(feeAccount, "CREDIT", feePaise));
            involvedAccounts.add(feeAccount);
        }

        String memo = cleanNote != null ? cleanNote : "Merchant payment to " + merchant.getName();
        TransferSagaExecutor.JournalPostingResult posted = sagaExecutor.postBalancedJournal(
                "MERCHANT_PAYMENT",
                transfer.getId(),
                sender.getId(),
                memo,
                amountPaise,
                lines,
                stepLogs
        );

        Transfer completedTransfer = sagaExecutor.captureHoldAndComplete(
                initiated.hold(), transfer, posted.journal(), stepLogs);

        return sagaExecutor.buildSendMoneyResponse(
                sender,
                senderWallet,
                involvedAccounts,
                completedTransfer,
                stepLogs,
                posted.journal(),
                posted.postings(),
                false
        );
    }
}
