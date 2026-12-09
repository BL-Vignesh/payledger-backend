package com.bridgelabz.payledger.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.Instant;
import java.util.List;

/**
 * Wallet transaction entry with optional ledger postings, saga steps, and failure details.
 */
public record WalletTransactionResponse(
        String id,
        String type,
        String direction,
        long amountPaise,
        long feePaise,
        String counterpartyName,
        String note,
        String status,
        Instant createdAt,
        String idempotencyKey,
        String journalId,
        List<SagaStepResponse> steps,
        JournalSummaryResponse journal,
        String failReasonCode,
        String failReasonMessage
) {
    public WalletTransactionResponse(
            String id,
            String type,
            String direction,
            long amountPaise,
            long feePaise,
            String counterpartyName,
            String note,
            String status,
            Instant createdAt,
            String idempotencyKey,
            String journalId,
            List<SagaStepResponse> steps,
            JournalSummaryResponse journal
    ) {
        this(id, type, direction, amountPaise, feePaise, counterpartyName, note, status,
                createdAt, idempotencyKey, journalId, steps, journal, null, null);
    }

    public record SagaStepResponse(String label, String state, String detail) {
    }

    public record JournalSummaryResponse(
            String id,
            String type,
            String referenceId,
            Instant postedAt,
            List<JournalLineResponse> lines,
            @JsonInclude(JsonInclude.Include.NON_NULL) String reversesJournalId
    ) {
        public JournalSummaryResponse(
                String id,
                String type,
                String referenceId,
                Instant postedAt,
                List<JournalLineResponse> lines
        ) {
            this(id, type, referenceId, postedAt, lines, null);
        }
    }

    public record JournalLineResponse(
            String accountId,
            String accountName,
            String accountType,
            String direction,
            long amountPaise
    ) {
    }
}
