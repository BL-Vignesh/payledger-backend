package com.bridgelabz.payledger.service;

import com.bridgelabz.payledger.dto.WalletTransactionResponse;
import com.bridgelabz.payledger.entity.Account;
import com.bridgelabz.payledger.entity.JournalEntry;
import com.bridgelabz.payledger.entity.Posting;
import com.bridgelabz.payledger.entity.SagaStepLog;
import com.bridgelabz.payledger.entity.Transfer;

import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Pure mapping helpers converting preloaded ledger journals, postings, and transfer sagas
 * into API transaction DTOs without incurring per-row database queries.
 */
final class TransactionViewMapper {

    private TransactionViewMapper() {
    }

    static WalletTransactionResponse toTransferTransactionResponse(
            Transfer transfer,
            Account viewerWallet,
            Map<Long, Account> accountsById,
            List<SagaStepLog> stepLogs,
            JournalEntry journal,
            List<Posting> journalPostings
    ) {
        boolean isOutgoing = transfer.getFromAccountId().equals(viewerWallet.getId());
        Long counterpartyAccountId = isOutgoing ? transfer.getToAccountId() : transfer.getFromAccountId();
        Account counterpartyAccount = accountsById.get(counterpartyAccountId);
        String counterpartyName = counterpartyAccount != null
                ? counterpartyAccount.getName()
                : "Wallet #" + counterpartyAccountId;

        List<WalletTransactionResponse.SagaStepResponse> steps = new ArrayList<>(stepLogs.size());
        for (SagaStepLog log : stepLogs) {
            steps.add(new WalletTransactionResponse.SagaStepResponse(
                    humanSagaStepLabel(log.getStep()),
                    mapSagaStepState(log.getOutcome()),
                    log.getDetail()
            ));
        }

        String journalCode = journal != null ? formatJournalCode(journal) : null;
        WalletTransactionResponse.JournalSummaryResponse journalSummary = journal != null
                ? buildJournalSummary(journal, journalPostings, accountsById)
                : null;

        String txId = transfer.getTransferNo() != null
                ? "TXN" + transfer.getTransferNo()
                : "TR-" + transfer.getId();

        return new WalletTransactionResponse(
                txId,
                transfer.getType(),
                isOutgoing ? "DEBIT" : "CREDIT",
                transfer.getAmount(),
                transfer.getFee(),
                counterpartyName,
                transfer.getNote(),
                transfer.getStatus(),
                transfer.getCreatedAt(),
                transfer.getIdempotencyKey().toString(),
                journalCode,
                steps,
                journalSummary,
                null,
                transfer.getFailReason()
        );
    }

    static WalletTransactionResponse toJournalTransactionResponse(
            JournalEntry journal,
            Account viewerWallet,
            List<Posting> postings,
            Map<Long, Account> accountsById
    ) {
        long amountPaise = 0L;
        String direction = "CREDIT";
        List<WalletTransactionResponse.JournalLineResponse> lines = new ArrayList<>(postings.size());

        for (Posting p : postings) {
            if (p.getAccountId().equals(viewerWallet.getId())) {
                amountPaise = p.getAmount();
                direction = p.getDirection();
            }
            lines.add(toJournalLine(p, accountsById.get(p.getAccountId())));
        }

        String journalCode = formatJournalCode(journal);
        String txType = "TOPUP".equals(journal.getType()) ? "TOPUP" : journal.getType();
        String counterparty = "TOPUP".equals(journal.getType()) ? "Razorpay (Test Mode)" : journal.getReferenceId();

        return new WalletTransactionResponse(
                "TXN-" + journal.getId(),
                txType,
                direction,
                amountPaise,
                0L,
                counterparty,
                journal.getMemo(),
                "COMPLETED",
                journal.getPostedAt(),
                journal.getReferenceType() + "-" + journal.getReferenceId(),
                journalCode,
                List.of(
                        new WalletTransactionResponse.SagaStepResponse("Payment intent created", "done", journal.getReferenceId()),
                        new WalletTransactionResponse.SagaStepResponse("Razorpay signature verified", "done", "HMAC-SHA256 OK"),
                        new WalletTransactionResponse.SagaStepResponse("Wallet credited", "done", journalCode)
                ),
                new WalletTransactionResponse.JournalSummaryResponse(
                        journalCode,
                        journal.getType(),
                        journal.getReferenceId(),
                        journal.getPostedAt(),
                        lines
                )
        );
    }

    static WalletTransactionResponse.JournalSummaryResponse buildJournalSummary(
            JournalEntry journal,
            List<Posting> postings,
            Map<Long, Account> accountsById
    ) {
        List<WalletTransactionResponse.JournalLineResponse> lines = new ArrayList<>(postings.size());
        for (Posting p : postings) {
            lines.add(toJournalLine(p, accountsById.get(p.getAccountId())));
        }
        return new WalletTransactionResponse.JournalSummaryResponse(
                formatJournalCode(journal),
                journal.getType(),
                journal.getReferenceId(),
                journal.getPostedAt(),
                lines
        );
    }

    static String formatJournalCode(JournalEntry journal) {
        Long number = journal.getJournalNo() != null ? journal.getJournalNo() : journal.getId();
        return "JE-" + number;
    }

    static String formatPaiseInr(long paise) {
        double rupees = paise / 100.0;
        NumberFormat fmt = NumberFormat.getNumberInstance(Locale.forLanguageTag("en-IN"));
        fmt.setMinimumFractionDigits(2);
        fmt.setMaximumFractionDigits(2);
        return "₹" + fmt.format(rupees);
    }

    private static WalletTransactionResponse.JournalLineResponse toJournalLine(Posting posting, Account acct) {
        return new WalletTransactionResponse.JournalLineResponse(
                acct != null ? acct.getAccountNo() : String.valueOf(posting.getAccountId()),
                acct != null ? acct.getName() : "Account #" + posting.getAccountId(),
                acct != null ? acct.getType() : "UNKNOWN",
                posting.getDirection(),
                posting.getAmount()
        );
    }

    private static String humanSagaStepLabel(String step) {
        return switch (step) {
            case "VALIDATE" -> "Validate request and limits";
            case "HOLD" -> "Place hold on funds";
            case "SCORE" -> "Fraud check";
            case "POST" -> "Post journal to ledger";
            case "CAPTURE" -> "Capture hold and complete";
            default -> step;
        };
    }

    private static String mapSagaStepState(String outcome) {
        return switch (outcome) {
            case "OK" -> "done";
            case "HELD" -> "held";
            case "FAILED", "COMPENSATED" -> "fail";
            default -> "done";
        };
    }
}
