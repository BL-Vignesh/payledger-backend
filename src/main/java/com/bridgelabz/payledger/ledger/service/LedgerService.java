package com.bridgelabz.payledger.ledger.service;

import com.bridgelabz.payledger.ledger.LedgerDtos.JournalEntrySummaryDto;
import org.springframework.security.core.Authentication;

/**
 * Service contract for ledger account provisioning and double-entry journal lookups.
 */
public interface LedgerService {

    /**
     * Ensures a {@code USER_WALLET} account (and its {@code balance_snapshot} via DB trigger)
     * exists for the given user. Returns the {@code account.account_no} (e.g. {@code AC10001}).
     */
    String ensureUserWalletAccount(Long userId, String userName);

    /**
     * Fetches a double-entry journal and its postings by journal display ID (e.g. {@code JE-200001})
     * or numeric {@code journal_no} / {@code id}.
     */
    JournalEntrySummaryDto getJournal(String journalId, Authentication authentication);
}
