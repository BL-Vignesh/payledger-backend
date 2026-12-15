package com.bridgelabz.payledger.service;

import com.bridgelabz.payledger.dto.SendMoneyResponse;
import com.bridgelabz.payledger.dto.WalletTransactionResponse;
import com.bridgelabz.payledger.entity.Account;
import com.bridgelabz.payledger.entity.AppUser;
import com.bridgelabz.payledger.entity.Hold;
import com.bridgelabz.payledger.entity.JournalEntry;
import com.bridgelabz.payledger.entity.Posting;
import com.bridgelabz.payledger.entity.SagaStepLog;
import com.bridgelabz.payledger.entity.Transfer;
import com.bridgelabz.payledger.repository.AccountRepository;
import com.bridgelabz.payledger.repository.HoldRepository;
import com.bridgelabz.payledger.repository.JournalEntryRepository;
import com.bridgelabz.payledger.repository.PostingRepository;
import com.bridgelabz.payledger.repository.SagaStepLogRepository;
import com.bridgelabz.payledger.repository.TransferRepository;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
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
 * Shared saga mechanics (idempotency replay check, hold reservation, balanced double-entry
 * journal posting, hold capture, saga step logging, and response assembly) used across
 * all {@link TransferProcessor} implementations.
 */
@Component
public class TransferSagaExecutor {

    private final WalletAccountService walletAccountService;
    private final TransferRepository transferRepository;
    private final HoldRepository holdRepository;
    private final SagaStepLogRepository sagaStepLogRepository;
    private final JournalEntryRepository journalEntryRepository;
    private final PostingRepository postingRepository;
    private final AccountRepository accountRepository;

    public TransferSagaExecutor(
            WalletAccountService walletAccountService,
            TransferRepository transferRepository,
            HoldRepository holdRepository,
            SagaStepLogRepository sagaStepLogRepository,
            JournalEntryRepository journalEntryRepository,
            PostingRepository postingRepository,
            AccountRepository accountRepository
    ) {
        this.walletAccountService = walletAccountService;
        this.transferRepository = transferRepository;
        this.holdRepository = holdRepository;
        this.sagaStepLogRepository = sagaStepLogRepository;
        this.journalEntryRepository = journalEntryRepository;
        this.postingRepository = postingRepository;
        this.accountRepository = accountRepository;
    }

    public UUID resolveIdempotencyKey(String headerValue) {
        if (!StringUtils.hasText(headerValue)) {
            return UUID.randomUUID();
        }
        try {
            return UUID.fromString(headerValue.trim());
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("Invalid Idempotency-Key UUID header");
        }
    }

    public Optional<SendMoneyResponse> findIdempotentReplay(
            AppUser sender,
            Account senderWallet,
            UUID idempotencyKey,
            Long expectedToAccountId,
            long expectedAmountPaise
    ) {
        Optional<Transfer> existingOpt = transferRepository.findByIdempotencyKey(idempotencyKey);
        if (existingOpt.isEmpty()) {
            return Optional.empty();
        }
        Transfer existing = existingOpt.get();
        if (!existing.getInitiatedBy().equals(sender.getId())) {
            throw new IllegalArgumentException("Idempotency key belongs to another user");
        }
        if (!existing.getAmount().equals(expectedAmountPaise)
                || !existing.getToAccountId().equals(expectedToAccountId)) {
            throw new IllegalArgumentException("Idempotency-Key reused with different transfer details");
        }
        return Optional.of(new SendMoneyResponse(
                walletAccountService.buildWalletSummary(sender, senderWallet),
                loadTransferTransactionResponse(existing, senderWallet),
                true
        ));
    }

    public InitiatedTransfer initiateAndReserveHold(
            String transferType,
            String holdReasonType,
            Account senderWallet,
            Long toAccountId,
            long amountPaise,
            long feePaise,
            String note,
            UUID idempotencyKey,
            Long initiatedBy,
            List<SagaStepLog> stepLogs
    ) {
        Transfer transfer = transferRepository.saveAndFlush(Transfer.initiate(
                transferType,
                senderWallet.getId(),
                toAccountId,
                amountPaise,
                feePaise,
                note,
                idempotencyKey,
                initiatedBy
        ));
        recordSagaStep(stepLogs, transfer.getId(), "VALIDATE", "OK", "Idempotency key accepted, limits OK");

        Hold hold = holdRepository.saveAndFlush(Hold.activeForTransfer(
                senderWallet.getId(),
                transfer.getId(),
                amountPaise,
                Instant.now().plus(15, ChronoUnit.MINUTES)
        ));
        if (!"TRANSFER".equals(holdReasonType)) {
            hold.setReasonType(holdReasonType);
            hold = holdRepository.saveAndFlush(hold);
        }

        transfer.markHeld(hold.getId());
        transfer = transferRepository.saveAndFlush(transfer);
        recordSagaStep(stepLogs, transfer.getId(), "HOLD", "OK",
                TransactionViewMapper.formatPaiseInr(amountPaise) + " reserved, expires in 15 min");
        return new InitiatedTransfer(transfer, hold);
    }

    public JournalPostingResult postBalancedJournal(
            String journalType,
            Long transferId,
            Long actorUserId,
            String memo,
            long totalAmountPaise,
            List<PostingLine> lines,
            List<SagaStepLog> stepLogs
    ) {
        assertBalancedPostings(lines);

        JournalEntry journal = new JournalEntry();
        journal.setType(journalType);
        journal.setReferenceType("TRANSFER");
        journal.setReferenceId(String.valueOf(transferId));
        journal.setActorType("CUSTOMER");
        journal.setActorId(String.valueOf(actorUserId));
        journal.setMemo(memo);
        JournalEntry savedJournal = journalEntryRepository.saveAndFlush(journal);

        List<Posting> entities = new ArrayList<>(lines.size());
        for (PostingLine line : lines) {
            entities.add(Posting.of(savedJournal.getId(), line.account().getId(), line.direction(), line.amountPaise()));
        }
        List<Posting> savedPostings = postingRepository.saveAllAndFlush(entities);

        JournalEntry refreshedJournal = journalEntryRepository.findById(savedJournal.getId()).orElse(savedJournal);
        String journalCode = TransactionViewMapper.formatJournalCode(refreshedJournal);
        recordSagaStep(stepLogs, transferId, "POST", "OK",
                journalCode + ": debits = credits = " + TransactionViewMapper.formatPaiseInr(totalAmountPaise));
        return new JournalPostingResult(refreshedJournal, savedPostings);
    }

    public Transfer captureHoldAndComplete(
            Hold hold,
            Transfer transfer,
            JournalEntry journal,
            List<SagaStepLog> stepLogs
    ) {
        hold.capture();
        holdRepository.saveAndFlush(hold);

        transfer.markCompleted(journal.getId());
        Transfer saved = transferRepository.saveAndFlush(transfer);
        recordSagaStep(stepLogs, saved.getId(), "CAPTURE", "OK", "Both parties notified");
        return saved;
    }

    public void recordSagaStep(
            List<SagaStepLog> stepLogs,
            Long transferId,
            String step,
            String outcome,
            String detail
    ) {
        SagaStepLog saved = sagaStepLogRepository.saveAndFlush(SagaStepLog.of(transferId, step, outcome, detail));
        stepLogs.add(saved);
    }

    public SendMoneyResponse buildSendMoneyResponse(
            AppUser sender,
            Account senderWallet,
            List<Account> involvedAccounts,
            Transfer transfer,
            List<SagaStepLog> stepLogs,
            JournalEntry journal,
            List<Posting> postings,
            boolean isIdempotentReplay
    ) {
        Map<Long, Account> accountsById = new HashMap<>(involvedAccounts.size() + 2);
        accountsById.put(senderWallet.getId(), senderWallet);
        for (Account acct : involvedAccounts) {
            accountsById.put(acct.getId(), acct);
        }

        WalletTransactionResponse txResponse = TransactionViewMapper.toTransferTransactionResponse(
                transfer, senderWallet, accountsById, stepLogs, journal, postings);
        return new SendMoneyResponse(
                walletAccountService.buildWalletSummary(sender, senderWallet),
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

    private static void assertBalancedPostings(List<PostingLine> lines) {
        if (lines.size() < 2) {
            throw new IllegalStateException("Double-entry journal requires at least 2 posting lines");
        }
        long net = 0L;
        for (PostingLine line : lines) {
            net += "DEBIT".equals(line.direction()) ? line.amountPaise() : -line.amountPaise();
        }
        if (net != 0L) {
            throw new IllegalStateException("Unbalanced double-entry journal postings (diff=" + net + ")");
        }
    }

    public record InitiatedTransfer(Transfer transfer, Hold hold) {
    }

    public record PostingLine(Account account, String direction, long amountPaise) {
    }

    public record JournalPostingResult(JournalEntry journal, List<Posting> postings) {
    }
}
