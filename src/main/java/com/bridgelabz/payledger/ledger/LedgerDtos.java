package com.bridgelabz.payledger.ledger;

import java.util.List;

/**
 * DTOs matching {@code payledger-frontend/src/features/wallet/types/wallet.types.ts}.
 */
public final class LedgerDtos {

    private LedgerDtos() {
    }

    public record JournalPostingLineDto(
            String accountId,
            String accountName,
            String accountType,
            String direction,
            long amountPaise
    ) {
    }

    public record JournalEntrySummaryDto(
            String id,
            String type,
            String referenceId,
            String postedAt,
            String reversesId,
            List<JournalPostingLineDto> lines
    ) {
    }
}
