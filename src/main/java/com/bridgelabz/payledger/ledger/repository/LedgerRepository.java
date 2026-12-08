package com.bridgelabz.payledger.ledger.repository;

import java.util.List;
import java.util.Optional;

public interface LedgerRepository {

    Optional<String> findUserWalletAccountNo(Long userId);

    Optional<Long> findUserWalletAccountId(Long userId);

    void insertUserWalletAccount(String accountNo, Long userId, String userName);

    Optional<JournalHeaderRow> findJournalHeader(long journalNoOrId);

    List<JournalPostingRow> findPostingsByJournalId(long journalId);

    record JournalHeaderRow(
            long id,
            long journalNo,
            String type,
            String referenceId,
            String postedAt,
            Long reversesJournalNo
    ) {
    }

    record JournalPostingRow(
            long accountPk,
            String accountNo,
            String accountName,
            String accountType,
            String direction,
            long amountPaise
    ) {
    }
}
