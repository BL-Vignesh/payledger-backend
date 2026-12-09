package com.bridgelabz.payledger.service;

import com.bridgelabz.payledger.dto.SendMoneyRequest;
import com.bridgelabz.payledger.dto.SendMoneyResponse;
import com.bridgelabz.payledger.dto.WalletSummaryResponse;
import com.bridgelabz.payledger.entity.Account;
import com.bridgelabz.payledger.entity.AppUser;
import com.bridgelabz.payledger.entity.FraudCase;
import com.bridgelabz.payledger.entity.KnownPayee;
import com.bridgelabz.payledger.entity.SagaStepLog;
import com.bridgelabz.payledger.entity.Tier;
import com.bridgelabz.payledger.entity.Transfer;
import com.bridgelabz.payledger.exception.UserNotFoundException;
import com.bridgelabz.payledger.repository.AppUserRepository;
import com.bridgelabz.payledger.repository.BalanceSnapshotRepository;
import com.bridgelabz.payledger.repository.FraudCaseRepository;
import com.bridgelabz.payledger.repository.KnownPayeeRepository;
import com.bridgelabz.payledger.repository.TierRepository;
import com.bridgelabz.payledger.repository.TransferRepository;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * {@link TransferProcessor} handling customer P2P wallet transfers, daily P2P limits,
 * recipient balance caps, and new-payee fraud review holds.
 */
@Component
public class P2pTransferProcessor implements TransferProcessor {

    private static final long DEFAULT_BALANCE_CAP_PAISE = 1_000_000L;
    private static final long NEW_PAYEE_REVIEW_AMOUNT_PAISE = 1_000_000L; // INR 10,000
    private static final int NEW_PAYEE_REVIEW_SCORE = 65;

    private final WalletAccountService walletAccountService;
    private final TransferSagaExecutor sagaExecutor;
    private final AppUserRepository appUserRepository;
    private final TierRepository tierRepository;
    private final BalanceSnapshotRepository balanceSnapshotRepository;
    private final KnownPayeeRepository knownPayeeRepository;
    private final FraudCaseRepository fraudCaseRepository;
    private final TransferRepository transferRepository;

    public P2pTransferProcessor(
            WalletAccountService walletAccountService,
            TransferSagaExecutor sagaExecutor,
            AppUserRepository appUserRepository,
            TierRepository tierRepository,
            BalanceSnapshotRepository balanceSnapshotRepository,
            KnownPayeeRepository knownPayeeRepository,
            FraudCaseRepository fraudCaseRepository,
            TransferRepository transferRepository
    ) {
        this.walletAccountService = walletAccountService;
        this.sagaExecutor = sagaExecutor;
        this.appUserRepository = appUserRepository;
        this.tierRepository = tierRepository;
        this.balanceSnapshotRepository = balanceSnapshotRepository;
        this.knownPayeeRepository = knownPayeeRepository;
        this.fraudCaseRepository = fraudCaseRepository;
        this.transferRepository = transferRepository;
    }

    @Override
    public String type() {
        return "P2P";
    }

    @Override
    public SendMoneyResponse process(AppUser sender, Account senderWallet, UUID idempotencyKey, SendMoneyRequest request) {
        if (!StringUtils.hasText(request.recipientId())) {
            throw new IllegalArgumentException("Recipient is required");
        }
        AppUser recipient = resolveRecipientUser(request.recipientId());
        if (recipient.getId().equals(sender.getId())) {
            throw new IllegalArgumentException("Cannot send money to your own wallet");
        }
        if (!"ACTIVE".equals(recipient.getStatus())) {
            throw new IllegalStateException("Recipient account is not active");
        }
        Account receiverWallet = walletAccountService.getOrCreateUserWallet(recipient);
        if (!"ACTIVE".equals(receiverWallet.getStatus())) {
            throw new IllegalStateException("Recipient wallet is not active");
        }

        Optional<SendMoneyResponse> replay = sagaExecutor.findIdempotentReplay(
                sender, senderWallet, idempotencyKey, receiverWallet.getId(), request.amountPaise());
        if (replay.isPresent()) {
            return replay.get();
        }

        long amountPaise = request.amountPaise();
        validateSenderLimitsAndRecipientCap(sender, senderWallet, recipient, receiverWallet, amountPaise);

        String cleanNote = StringUtils.hasText(request.note()) ? request.note().trim() : null;
        List<SagaStepLog> stepLogs = new ArrayList<>(5);

        TransferSagaExecutor.InitiatedTransfer initiated = sagaExecutor.initiateAndReserveHold(
                "P2P", "TRANSFER", senderWallet, receiverWallet.getId(),
                amountPaise, 0L, cleanNote, idempotencyKey, sender.getId(), stepLogs
        );
        Transfer transfer = initiated.transfer();

        Optional<KnownPayee> existingPayee = knownPayeeRepository
                .findByUserIdAndPayeeAccountId(sender.getId(), receiverWallet.getId());
        if (existingPayee.isEmpty() && amountPaise > NEW_PAYEE_REVIEW_AMOUNT_PAISE) {
            return holdForFraudReview(sender, senderWallet, receiverWallet, transfer, stepLogs);
        }

        transfer.setFraudScore(0);
        transfer.setSagaStep("SCORE");
        sagaExecutor.recordSagaStep(stepLogs, transfer.getId(), "SCORE", "OK", "Score 0 (review at 60)");

        String memo = cleanNote != null ? cleanNote : "P2P transfer to " + recipient.getName();
        TransferSagaExecutor.JournalPostingResult posted = sagaExecutor.postBalancedJournal(
                "P2P_TRANSFER",
                transfer.getId(),
                sender.getId(),
                memo,
                amountPaise,
                List.of(
                        new TransferSagaExecutor.PostingLine(senderWallet, "DEBIT", amountPaise),
                        new TransferSagaExecutor.PostingLine(receiverWallet, "CREDIT", amountPaise)
                ),
                stepLogs
        );

        Transfer completedTransfer = sagaExecutor.captureHoldAndComplete(
                initiated.hold(), transfer, posted.journal(), stepLogs);

        KnownPayee payeeRecord = existingPayee.orElseGet(() -> KnownPayee.create(sender.getId(), receiverWallet.getId()));
        payeeRecord.recordPayment();
        knownPayeeRepository.saveAndFlush(payeeRecord);

        return sagaExecutor.buildSendMoneyResponse(
                sender,
                senderWallet,
                List.of(receiverWallet),
                completedTransfer,
                stepLogs,
                posted.journal(),
                posted.postings(),
                false
        );
    }

    private void validateSenderLimitsAndRecipientCap(
            AppUser sender,
            Account senderWallet,
            AppUser recipient,
            Account receiverWallet,
            long amountPaise
    ) {
        WalletSummaryResponse summaryBefore = walletAccountService.buildWalletSummary(sender, senderWallet);
        if (!summaryBefore.limits().p2pAllowed()) {
            throw new IllegalStateException("Full KYC is required to unlock P2P transfers");
        }
        if (amountPaise > summaryBefore.availableBalancePaise()) {
            throw new IllegalArgumentException("Insufficient available balance");
        }
        long remainingDailyP2p = Math.max(
                0L,
                summaryBefore.limits().p2pDailyLimitPaise() - summaryBefore.limits().p2pSentTodayPaise()
        );
        if (amountPaise > remainingDailyP2p) {
            throw new IllegalArgumentException("Amount exceeds remaining daily P2P limit");
        }
        if (summaryBefore.limits().txnCountToday() >= summaryBefore.limits().txnCountDailyLimit()) {
            throw new IllegalArgumentException("Daily transaction count limit exceeded");
        }

        String receiverTierCode = StringUtils.hasText(recipient.getTierCode()) ? recipient.getTierCode() : "BASIC";
        Tier receiverTier = tierRepository.findById(receiverTierCode).orElse(null);
        long receiverCap = receiverTier != null ? receiverTier.getBalanceCap() : DEFAULT_BALANCE_CAP_PAISE;
        Long rawReceiverBalance = balanceSnapshotRepository.findBalanceByAccountId(receiverWallet.getId());
        long receiverBalance = rawReceiverBalance != null ? rawReceiverBalance : 0L;
        if (receiverBalance + amountPaise > receiverCap) {
            throw new IllegalArgumentException("Recipient wallet balance cap exceeded");
        }
    }

    private SendMoneyResponse holdForFraudReview(
            AppUser sender,
            Account senderWallet,
            Account receiverWallet,
            Transfer transfer,
            List<SagaStepLog> stepLogs
    ) {
        transfer.markUnderReview(NEW_PAYEE_REVIEW_SCORE);
        Transfer savedTransfer = transferRepository.saveAndFlush(transfer);
        sagaExecutor.recordSagaStep(stepLogs, savedTransfer.getId(), "SCORE", "HELD",
                "Score 65: held for review (new payee > ₹10,000)");

        fraudCaseRepository.saveAndFlush(FraudCase.openForTransfer(
                savedTransfer.getId(),
                NEW_PAYEE_REVIEW_SCORE,
                "New payee high-value P2P transfer held for manual review"
        ));

        return sagaExecutor.buildSendMoneyResponse(
                sender,
                senderWallet,
                List.of(receiverWallet),
                savedTransfer,
                stepLogs,
                null,
                List.of(),
                false
        );
    }

    private AppUser resolveRecipientUser(String recipientId) {
        String trimmed = recipientId.trim();
        try {
            long numericId = Long.parseLong(trimmed);
            Optional<AppUser> byId = appUserRepository.findById(numericId);
            if (byId.isPresent()) {
                return byId.get();
            }
        } catch (NumberFormatException ignored) {
            // Try Keycloak UUID or username below.
        }
        return appUserRepository.findByKeycloakUserId(trimmed)
                .or(() -> appUserRepository.findByUsernameIgnoreCase(trimmed))
                .orElseThrow(() -> new UserNotFoundException("Selected recipient was not found: " + recipientId));
    }
}
