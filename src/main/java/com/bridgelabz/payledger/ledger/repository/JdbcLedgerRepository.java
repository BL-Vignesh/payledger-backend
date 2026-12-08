package com.bridgelabz.payledger.ledger.repository;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public class JdbcLedgerRepository implements LedgerRepository {

    private final JdbcClient jdbcClient;

    public JdbcLedgerRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    @Override
    public Optional<String> findUserWalletAccountNo(Long userId) {
        return jdbcClient.sql("""
                        SELECT account_no FROM payledger.account
                         WHERE owner_type = 'USER' AND owner_id = :userId AND type = 'USER_WALLET'
                        """)
                .param("userId", userId)
                .query(String.class)
                .optional();
    }

    @Override
    public Optional<Long> findUserWalletAccountId(Long userId) {
        return jdbcClient.sql("""
                        SELECT id FROM payledger.account
                         WHERE owner_type = 'USER' AND owner_id = :userId AND type = 'USER_WALLET'
                        """)
                .param("userId", userId)
                .query(Long.class)
                .optional();
    }

    @Override
    public void insertUserWalletAccount(String accountNo, Long userId, String userName) {
        jdbcClient.sql("""
                        INSERT INTO payledger.account
                            (account_no, owner_type, owner_id, type, name, currency, normal_side, allow_negative, status)
                        VALUES
                            (:accountNo, 'USER', :userId, 'USER_WALLET', :name, 'INR', 'CREDIT', false, 'ACTIVE')
                        ON CONFLICT (owner_type, owner_id, type) DO NOTHING
                        """)
                .param("accountNo", accountNo)
                .param("userId", userId)
                .param("name", userName)
                .update();
    }

    @Override
    public Optional<JournalHeaderRow> findJournalHeader(long journalNoOrId) {
        return jdbcClient.sql("""
                        SELECT je.id, je.journal_no, je.type, je.reference_id, je.posted_at,
                               rev.journal_no AS reverses_journal_no
                          FROM payledger.journal_entry je
                     LEFT JOIN payledger.journal_entry rev ON rev.id = je.reverses_id
                         WHERE je.journal_no = :num OR je.id = :num
                        """)
                .param("num", journalNoOrId)
                .query((rs, rowNum) -> new JournalHeaderRow(
                        rs.getLong("id"),
                        rs.getLong("journal_no"),
                        rs.getString("type"),
                        rs.getString("reference_id"),
                        rs.getObject("posted_at", OffsetDateTime.class).toInstant().toString(),
                        rs.getObject("reverses_journal_no", Long.class)
                ))
                .optional();
    }

    @Override
    public List<JournalPostingRow> findPostingsByJournalId(long journalId) {
        return jdbcClient.sql("""
                        SELECT a.id AS account_pk, a.account_no, a.name AS account_name,
                               a.type AS account_type, p.direction, p.amount
                          FROM payledger.posting p
                          JOIN payledger.account a ON a.id = p.account_id
                         WHERE p.journal_id = :journalId
                         ORDER BY p.id ASC
                        """)
                .param("journalId", journalId)
                .query((rs, rowNum) -> new JournalPostingRow(
                        rs.getLong("account_pk"),
                        rs.getString("account_no"),
                        rs.getString("account_name"),
                        rs.getString("account_type"),
                        rs.getString("direction"),
                        rs.getLong("amount")
                ))
                .list();
    }
}
