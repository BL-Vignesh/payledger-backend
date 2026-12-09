package com.bridgelabz.payledger.repository;

import com.bridgelabz.payledger.entity.JournalEntry;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Persistence operations for {@code payledger.journal_entry}.
 */
public interface JournalEntryRepository extends JpaRepository<JournalEntry, Long> {

    Optional<JournalEntry> findByJournalNo(Long journalNo);

    Optional<JournalEntry> findByReferenceTypeAndReferenceIdAndType(
            String referenceType,
            String referenceId,
            String type
    );

    @Query(
            value = """
                    SELECT je.*
                    FROM payledger.journal_entry je
                    JOIN payledger.posting p ON p.journal_id = je.id
                    WHERE p.account_id = :accountId
                    ORDER BY je.posted_at DESC, je.id DESC
                    LIMIT :limit
                    """,
            nativeQuery = true
    )
    List<JournalEntry> findRecentByAccountId(@Param("accountId") Long accountId, @Param("limit") int limit);

    @Query(
            value = """
                    SELECT COALESCE(SUM(p.amount), 0)
                    FROM payledger.posting p
                    JOIN payledger.journal_entry je ON je.id = p.journal_id
                    WHERE p.account_id = :accountId
                      AND je.type = 'TOPUP'
                      AND p.direction = 'CREDIT'
                      AND je.posted_at >= :since
                    """,
            nativeQuery = true
    )
    Long sumTopupsSince(@Param("accountId") Long accountId, @Param("since") Instant since);

    @Query(
            value = """
                    SELECT COUNT(DISTINCT je.id)
                    FROM payledger.journal_entry je
                    JOIN payledger.posting p ON p.journal_id = je.id
                    WHERE p.account_id = :accountId
                      AND je.posted_at >= :since
                    """,
            nativeQuery = true
    )
    Long countTxnsSince(@Param("accountId") Long accountId, @Param("since") Instant since);
}
