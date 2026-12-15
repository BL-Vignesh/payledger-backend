package com.bridgelabz.payledger.repository;

import com.bridgelabz.payledger.entity.Transfer;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Persistence operations for {@code payledger.transfer}.
 */
public interface TransferRepository extends JpaRepository<Transfer, Long> {

    Optional<Transfer> findByIdempotencyKey(UUID idempotencyKey);

    Optional<Transfer> findByJournalId(Long journalId);

    List<Transfer> findByJournalIdIn(Collection<Long> journalIds);

    @Query(
            value = """
                    SELECT COALESCE(SUM(amount), 0)
                    FROM payledger.transfer
                    WHERE from_account_id = :fromAccountId
                      AND type = 'P2P'
                      AND status IN ('COMPLETED', 'UNDER_REVIEW', 'HELD')
                      AND created_at >= :since
                    """,
            nativeQuery = true
    )
    Long sumP2pSentSince(@Param("fromAccountId") Long fromAccountId, @Param("since") Instant since);

    @Query(
            value = """
                    SELECT *
                    FROM payledger.transfer
                    WHERE (from_account_id = :accountId OR to_account_id = :accountId)
                      AND journal_id IS NULL
                    ORDER BY created_at DESC, id DESC
                    LIMIT :limit
                    """,
            nativeQuery = true
    )
    List<Transfer> findRecentNonPostedByAccountId(@Param("accountId") Long accountId, @Param("limit") int limit);
}
