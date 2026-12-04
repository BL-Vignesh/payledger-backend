package com.bridgelabz.payledger.dto;

import java.time.Instant;
import java.util.List;

/**
 * Wallet transaction entry with optional ledger postings and step breakdown.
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
        JournalSummaryResponse journal
) {
    public record SagaStepResponse(String label, String state, String detail) {
    }

    public record JournalSummaryResponse(
            String id,
            String type,
            String referenceId,
            Instant postedAt,
            List<JournalLineResponse> lines
    ) {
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
