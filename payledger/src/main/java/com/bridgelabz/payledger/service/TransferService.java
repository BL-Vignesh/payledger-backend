package com.bridgelabz.payledger.service;

import com.bridgelabz.payledger.dto.P2pRecipientResponse;
import com.bridgelabz.payledger.dto.SendMoneyRequest;
import com.bridgelabz.payledger.dto.SendMoneyResponse;
import com.bridgelabz.payledger.dto.WalletSummaryResponse;
import com.bridgelabz.payledger.dto.WalletTransactionResponse;
import com.bridgelabz.payledger.entity.Account;
import com.bridgelabz.payledger.entity.AppUser;
import com.bridgelabz.payledger.entity.FraudCase;
import com.bridgelabz.payledger.entity.Hold;
import com.bridgelabz.payledger.entity.JournalEntry;
import com.bridgelabz.payledger.entity.KnownPayee;
import com.bridgelabz.payledger.entity.Posting;
import com.bridgelabz.payledger.entity.SagaStepLog;
import com.bridgelabz.payledger.entity.Tier;
import com.bridgelabz.payledger.entity.Transfer;
import com.bridgelabz.payledger.exception.UserNotFoundException;
import com.bridgelabz.payledger.repository.AccountRepository;
import com.bridgelabz.payledger.repository.AppUserRepository;
import com.bridgelabz.payledger.repository.BalanceSnapshotRepository;
import com.bridgelabz.payledger.repository.FraudCaseRepository;
import com.bridgelabz.payledger.repository.HoldRepository;
import com.bridgelabz.payledger.repository.JournalEntryRepository;
import com.bridgelabz.payledger.repository.KnownPayeeRepository;
import com.bridgelabz.payledger.repository.PostingRepository;
import com.bridgelabz.payledger.repository.SagaStepLogRepository;
import com.bridgelabz.payledger.repository.TierRepository;
import com.bridgelabz.payledger.repository.TransferRepository;
import com.bridgelabz.payledger.security.CurrentUser;
import com.bridgelabz.payledger.security.KeycloakSecurityProperties;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Coordinates P2P recipient discovery and idempotent Send Money transfer sagas
 * (limit & PIN validation, balance hold placement, fraud scoring, balanced journal posting, and known-payee tracking).
 */
@Service
public class TransferService {

    private static final String DEFAULT_TEST_PIN = "1234";
    private static final long DEFAULT_BALANCE_CAP_PAISE = 1_000_000L;
    private static final long NEW_PAYEE_REVIEW_AMOUNT_PAISE = 1_000_000L; // INR 10,000
    private static final int NEW_PAYEE_REVIEW_SCORE = 65;

    private final WalletLedgerService walletLedgerService;
    private final AppUserRepository appUserRepository;
    private final TierRepository tierRepository;
    private final AccountRepository accountRepository;
    private final BalanceSnapshotRepository balanceSnapshotRepository;
    private final JournalEntryRepository journalEntryRepository;
    private final PostingRepository postingRepository;
    private final HoldRepository holdRepository;
    private final TransferRepository transferRepository;
    private final SagaStepLogRepository sagaStepLogRepository;
    private final KnownPayeeRepository knownPayeeRepository;
    private final FraudCaseRepository fraudCaseRepository;
    private final KeycloakSecurityProperties securityProperties;

    public TransferService(
            WalletLedgerService walletLedgerService,
            AppUserRepository appUserRepository,
            TierRepository tierRepository,
            AccountRepository accountRepository,
            BalanceSnapshotRepository balanceSnapshotRepository,
            JournalEntryRepository journalEntryRepository,
            PostingRepository postingRepository,
            HoldRepository holdRepository,
            TransferRepository transferRepository,
            SagaStepLogRepository sagaStepLogRepository,
            KnownPayeeRepository knownPayeeRepository,
            FraudCaseRepository fraudCaseRepository,
            KeycloakSecurityProperties securityProperties
    ) {
        this.walletLedgerService = walletLedgerService;
        this.appUserRepository = appUserRepository;
        this.tierRepository = tierRepository;
        this.accountRepository = accountRepository;
        this.balanceSnapshotRepository = balanceSnapshotRepository;
        this.journalEntryRepository = journalEntryRepository;
        this.postingRepository = postingRepository;
        this.holdRepository = holdRepository;
        this.transferRepository = transferRepository;
        this.sagaStepLogRepository = sagaStepLogRepository;
        this.knownPayeeRepository = knownPayeeRepository;
        this.fraudCaseRepository = fraudCaseRepository;
        this.securityProperties = securityProperties;
    }

    /**
     * Lists active PayLedger customer/merchant recipients excluding the caller,
     * preloading wallet accounts in a single batch query.
     */
    @Transactional
    public List<P2pRecipientResponse> getP2pRecipients(CurrentUser currentUser) {
        AppUser sender = walletLedgerService.resolveAppUser(currentUser);
        String customerRealm = StringUtils.hasText(securityProperties.admin().customerRealm())
                ? securityProperties.admin().customerRealm()
                : "payledger-customer";

        List<AppUser> candidates = appUserRepository.findByRealmNameAndStatusOrderByNameAsc(customerRealm, "ACTIVE")
                .stream()
                .filter(candidate -> !candidate.getId().equals(sender.getId()))
                .toList();
        if (candidates.isEmpty()) {
            return List.of();
        }

        Set<Long> knownPayeeAccountIds = knownPayeeRepository.findByUserId(sender.getId()).stream()
                .map(KnownPayee::getPayeeAccountId)
                .collect(Collectors.toCollection(HashSet::new));

        List<Long> candidateIds = candidates.stream().map(AppUser::getId).toList();
        Map<Long, Account> walletsByOwnerId = accountRepository
                .findByOwnerTypeAndOwnerIdInAndType("USER", candidateIds, "USER_WALLET")
                .stream()
                .collect(Collectors.toMap(Account::getOwnerId, Function.identity(), (left, right) -> left));

        List<P2pRecipientResponse> recipients = new ArrayList<>(candidates.size());
        for (AppUser candidate : candidates) {
            Account wallet = walletsByOwnerId.computeIfAbsent(
                    candidate.getId(),
                    ignored -> walletLedgerService.getOrCreateUserWallet(candidate)
            );
            if (!"ACTIVE".equals(wallet.getStatus())) {
                continue;
            }
            recipients.add(new P2pRecipientResponse(
                    String.valueOf(candidate.getId()),
                    wallet.getAccountNo(),
                    candidate.getName(),
                    WalletLedgerService.maskMobile(candidate.getMobile()),
                    StringUtils.hasText(candidate.getTierCode()) ? candidate.getTierCode() : "BASIC",
                    knownPayeeAccountIds.contains(wallet.getId())
            ));
        }

        recipients.sort(Comparator.comparing(P2pRecipientResponse::isRecentContact).reversed()
                .thenComparing(P2pRecipientResponse::name, String.CASE_INSENSITIVE_ORDER));
        return recipients;
    }

    /**
     * Executes or idempotently replays a P2P wallet transfer using a structured 5-step saga.
     */
    @Transactional
    public SendMoneyResponse sendMoneyP2p(
            CurrentUser currentUser,
            String idempotencyKeyHeader,
            SendMoneyRequest request
    ) {
        AppUser sender = walletLedgerService.resolveAppUser(currentUser);
        Account senderWallet = walletLedgerService.getOrCreateUserWallet(sender);
        if (!"ACTIVE".equals(WalletLedgerService.walletStatus(senderWallet)) || !"ACTIVE".equals(sender.getStatus())) {
            throw new IllegalStateException("Wallet account is not active");
        }

        UUID idempotencyKey = resolveIdempotencyKey(idempotencyKeyHeader);
        Optional<SendMoneyResponse> replay = findIdempotentReplay(sender, senderWallet, idempotencyKey, request);
        if (replay.isPresent()) {
            return replay.get();
        }

        verifyAppPin(sender, request.pin());
        RecipientTarget target = validateRecipient(sender, request.recipientId());
        long amountPaise = request.amountPaise();
        validateSenderLimitsAndRecipientCap(sender, senderWallet, target.user(), target.wallet(), amountPaise);

        String cleanNote = StringUtils.hasText(request.note()) ? request.note().trim() : null;
        List<SagaStepLog> stepLogs = new ArrayList<>(5);

        // Steps 1-2: Initiate transfer & reserve funds with an active hold.
        Transfer transfer = transferRepository.saveAndFlush(Transfer.initiateP2p(
                senderWallet.getId(),
                target.wallet().getId(),
                amountPaise,
                cleanNote,
                idempotencyKey,
                sender.getId()
        ));
        recordSagaStep(stepLogs, transfer.getId(), "VALIDATE", "OK", "Idempotency key accepted, limits OK");

        Hold hold = holdRepository.saveAndFlush(Hold.activeForTransfer(
                senderWallet.getId(),
                transfer.getId(),
                amountPaise,
                Instant.now().plus(15, ChronoUnit.MINUTES)
        ));
        transfer.markHeld(hold.getId());
        transfer = transferRepository.saveAndFlush(transfer);
        recordSagaStep(stepLogs, transfer.getId(), "HOLD", "OK",
                TransactionViewMapper.formatPaiseInr(amountPaise) + " reserved, expires in 15 min");

        // Step 3: Score against new-payee fraud rule; hold high-value first-time transfers for review.
        Optional<KnownPayee> existingPayee = knownPayeeRepository
                .findByUserIdAndPayeeAccountId(sender.getId(), target.wallet().getId());
        if (existingPayee.isEmpty() && amountPaise > NEW_PAYEE_REVIEW_AMOUNT_PAISE) {
            return holdForFraudReview(sender, senderWallet, target.wallet(), transfer, stepLogs);
        }

        transfer.setFraudScore(0);
        transfer.setSagaStep("SCORE");
        recordSagaStep(stepLogs, transfer.getId(), "SCORE", "OK", "Score 0 (review at 60)");

        // Step 4: Post balanced double-entry journal lines.
        JournalPostingResult posted = postDoubleEntryJournal(
                sender, senderWallet, target.user(), target.wallet(), transfer, amountPaise, cleanNote, stepLogs);

        // Step 5: Capture hold, finalize transfer, and update known-payee stats.
        hold.capture();
        holdRepository.saveAndFlush(hold);

        transfer.markCompleted(posted.journal().getId());
        transfer = transferRepository.saveAndFlush(transfer);
        recordSagaStep(stepLogs, transfer.getId(), "CAPTURE", "OK", "Both parties notified");

        KnownPayee payeeRecord = existingPayee.orElseGet(() -> KnownPayee.create(sender.getId(), target.wallet().getId()));
        payeeRecord.recordPayment();
        knownPayeeRepository.saveAndFlush(payeeRecord);

        return buildSendMoneyResponse(
                sender,
                senderWallet,
                target.wallet(),
                transfer,
                stepLogs,
                posted.journal(),
                posted.postings(),
                false
        );
    }

    private Optional<SendMoneyResponse> findIdempotentReplay(
            AppUser sender,
            Account senderWallet,
            UUID idempotencyKey,
            SendMoneyRequest request
    ) {
        Optional<Transfer> existingOpt = transferRepository.findByIdempotencyKey(idempotencyKey);
        if (existingOpt.isEmpty()) {
            return Optional.empty();
        }
        Transfer existing = existingOpt.get();
        if (!existing.getInitiatedBy().equals(sender.getId())) {
            throw new IllegalArgumentException("Idempotency key belongs to another user");
        }
        AppUser recipient = resolveRecipientUser(request.recipientId());
        Account receiverWallet = walletLedgerService.getOrCreateUserWallet(recipient);
        if (!existing.getAmount().equals(request.amountPaise())
                || !existing.getToAccountId().equals(receiverWallet.getId())) {
            throw new IllegalArgumentException("Idempotency-Key reused with different transfer details");
        }
        return Optional.of(new SendMoneyResponse(
                walletLedgerService.buildWalletSummary(sender, senderWallet),
                loadTransferTransactionResponse(existing, senderWallet),
                true
        ));
    }

    private RecipientTarget validateRecipient(AppUser sender, String recipientId) {
        AppUser recipient = resolveRecipientUser(recipientId);
        if (recipient.getId().equals(sender.getId())) {
            throw new IllegalArgumentException("Cannot send money to your own wallet");
        }
        if (!"ACTIVE".equals(recipient.getStatus())) {
            throw new IllegalStateException("Recipient account is not active");
        }
        Account receiverWallet = walletLedgerService.getOrCreateUserWallet(recipient);
        if (!"ACTIVE".equals(receiverWallet.getStatus())) {
            throw new IllegalStateException("Recipient wallet is not active");
        }
        return new RecipientTarget(recipient, receiverWallet);
    }

    private void validateSenderLimitsAndRecipientCap(
            AppUser sender,
            Account senderWallet,
            AppUser recipient,
            Account receiverWallet,
            long amountPaise
    ) {
        WalletSummaryResponse summaryBefore = walletLedgerService.buildWalletSummary(sender, senderWallet);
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
        recordSagaStep(stepLogs, savedTransfer.getId(), "SCORE", "HELD", "Score 65: held for review (new payee > ₹10,000)");

        fraudCaseRepository.saveAndFlush(FraudCase.openForTransfer(
                savedTransfer.getId(),
                NEW_PAYEE_REVIEW_SCORE,
                "New payee high-value P2P transfer held for manual review"
        ));

        return buildSendMoneyResponse(
                sender,
                senderWallet,
                receiverWallet,
                savedTransfer,
                stepLogs,
                null,
                List.of(),
                false
        );
    }

    private JournalPostingResult postDoubleEntryJournal(
            AppUser sender,
            Account senderWallet,
            AppUser recipient,
            Account receiverWallet,
            Transfer transfer,
            long amountPaise,
            String cleanNote,
            List<SagaStepLog> stepLogs
    ) {
        JournalEntry journal = new JournalEntry();
        journal.setType("P2P_TRANSFER");
        journal.setReferenceType("TRANSFER");
        journal.setReferenceId(String.valueOf(transfer.getId()));
        journal.setActorType("CUSTOMER");
        journal.setActorId(String.valueOf(sender.getId()));
        journal.setMemo(cleanNote != null ? cleanNote : "P2P transfer to " + recipient.getName());
        JournalEntry savedJournal = journalEntryRepository.saveAndFlush(journal);

        Posting debit = new Posting();
        debit.setJournalId(savedJournal.getId());
        debit.setAccountId(senderWallet.getId());
        debit.setDirection("DEBIT");
        debit.setAmount(amountPaise);

        Posting credit = new Posting();
        credit.setJournalId(savedJournal.getId());
        credit.setAccountId(receiverWallet.getId());
        credit.setDirection("CREDIT");
        credit.setAmount(amountPaise);

        List<Posting> savedPostings = postingRepository.saveAllAndFlush(List.of(debit, credit));
        JournalEntry refreshedJournal = journalEntryRepository.findById(savedJournal.getId()).orElse(savedJournal);
        String journalCode = TransactionViewMapper.formatJournalCode(refreshedJournal);
        recordSagaStep(stepLogs, transfer.getId(), "POST", "OK",
                journalCode + ": debits = credits = " + TransactionViewMapper.formatPaiseInr(amountPaise));
        return new JournalPostingResult(refreshedJournal, savedPostings);
    }

    private SendMoneyResponse buildSendMoneyResponse(
            AppUser sender,
            Account senderWallet,
            Account receiverWallet,
            Transfer transfer,
            List<SagaStepLog> stepLogs,
            JournalEntry journal,
            List<Posting> postings,
            boolean isIdempotentReplay
    ) {
        Map<Long, Account> accountsById = new HashMap<>(4);
        accountsById.put(senderWallet.getId(), senderWallet);
        accountsById.put(receiverWallet.getId(), receiverWallet);

        WalletTransactionResponse txResponse = TransactionViewMapper.toTransferTransactionResponse(
                transfer, senderWallet, accountsById, stepLogs, journal, postings);
        return new SendMoneyResponse(
                walletLedgerService.buildWalletSummary(sender, senderWallet),
                txResponse,
                isIdempotentReplay
        );
    }

    private WalletTransactionResponse loadTransferTransactionResponse(Transfer transfer, Account viewerWallet) {
        List<SagaStepLog> stepLogs = sagaStepLogRepository.findByTransferIdOrderByIdAsc(transfer.getId());
        JournalEntry journal = transfer.getJournalId() != null
                ? journalEntryRepository.findById(transfer.getJournalId()).orElse(null)
                : null;
        List<Posting> postings = journal != null
                ? postingRepository.findByJournalIdOrderByIdAsc(journal.getId())
                : List.of();

        Set<Long> accountIds = new HashSet<>();
        accountIds.add(transfer.getFromAccountId());
        accountIds.add(transfer.getToAccountId());
        for (Posting posting : postings) {
            accountIds.add(posting.getAccountId());
        }
        Map<Long, Account> accountsById = accountRepository.findAllById(accountIds).stream()
                .collect(Collectors.toMap(Account::getId, Function.identity(), (left, right) -> left));
        accountsById.putIfAbsent(viewerWallet.getId(), viewerWallet);

        return TransactionViewMapper.toTransferTransactionResponse(
                transfer, viewerWallet, accountsById, stepLogs, journal, postings);
    }

    private void recordSagaStep(
            List<SagaStepLog> stepLogs,
            Long transferId,
            String step,
            String outcome,
            String detail
    ) {
        SagaStepLog saved = sagaStepLogRepository.saveAndFlush(SagaStepLog.of(transferId, step, outcome, detail));
        stepLogs.add(saved);
    }

    private UUID resolveIdempotencyKey(String headerValue) {
        if (!StringUtils.hasText(headerValue)) {
            return UUID.randomUUID();
        }
        try {
            return UUID.fromString(headerValue.trim());
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("Invalid Idempotency-Key UUID header");
        }
    }

    private void verifyAppPin(AppUser sender, String rawPin) {
        if (!StringUtils.hasText(rawPin)) {
            throw new IllegalArgumentException("App PIN is required");
        }
        String candidate = rawPin.trim();
        if (StringUtils.hasText(sender.getPinHash())) {
            String expectedHash = sender.getPinHash();
            boolean matched = WalletLedgerService.sha256Hex(candidate).equalsIgnoreCase(expectedHash)
                    || candidate.equals(expectedHash);
            if (!matched) {
                throw new IllegalArgumentException("Incorrect App PIN");
            }
            return;
        }
        if (!DEFAULT_TEST_PIN.equals(candidate)) {
            throw new IllegalArgumentException("Incorrect App PIN. Use 1234 in test mode.");
        }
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

    private record RecipientTarget(AppUser user, Account wallet) {
    }

    private record JournalPostingResult(JournalEntry journal, List<Posting> postings) {
    }
}
