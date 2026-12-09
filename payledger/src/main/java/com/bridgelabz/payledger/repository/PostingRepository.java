package com.bridgelabz.payledger.repository;

import com.bridgelabz.payledger.entity.Posting;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;

/**
 * Persistence operations for {@code payledger.posting}.
 */
public interface PostingRepository extends JpaRepository<Posting, Long> {

    List<Posting> findByJournalIdOrderByIdAsc(Long journalId);

    List<Posting> findByJournalIdInOrderByIdAsc(Collection<Long> journalIds);

    @Query(
            value = """
                    SELECT COALESCE(SUM(
                        CASE WHEN p.direction = a.normal_side THEN p.amount ELSE -p.amount END
                    ), 0)
                    FROM payledger.posting p
                    JOIN payledger.journal_entry je ON je.id = p.journal_id
                    JOIN payledger.account a ON a.id = p.account_id
                    WHERE p.account_id = :accountId
                      AND je.posted_at < :before
                    """,
            nativeQuery = true
    )
    Long sumSignedBalanceBefore(@Param("accountId") Long accountId, @Param("before") Instant before);

    @Query(
            value = """
                    SELECT COALESCE(SUM(
                        CASE WHEN p.direction = a.normal_side THEN p.amount ELSE -p.amount END
                    ), 0)
                    FROM payledger.posting p
                    JOIN payledger.journal_entry je ON je.id = p.journal_id
                    JOIN payledger.account a ON a.id = p.account_id
                    WHERE p.account_id = :accountId
                      AND (je.posted_at < :postedAt OR (je.posted_at = :postedAt AND p.id <= :postingId))
                    """,
            nativeQuery = true
    )
    Long sumSignedBalanceUpTo(
            @Param("accountId") Long accountId,
            @Param("postedAt") Instant postedAt,
            @Param("postingId") Long postingId
    );

    @Query(
            value = """
                    SELECT
                        COALESCE(SUM(CASE WHEN p.direction = 'CREDIT' THEN p.amount ELSE 0 END), 0) AS totalCredits,
                        COALESCE(SUM(CASE WHEN p.direction = 'DEBIT'  THEN p.amount ELSE 0 END), 0) AS totalDebits,
                        COUNT(*) AS totalCount
                    FROM payledger.posting p
                    JOIN payledger.journal_entry je ON je.id = p.journal_id
                    WHERE p.account_id = :accountId
                      AND je.posted_at >= :fromInclusive
                      AND je.posted_at < :toExclusive
                    """,
            nativeQuery = true
    )
    StatementPeriodAggregate summarizePeriodActivity(
            @Param("accountId") Long accountId,
            @Param("fromInclusive") Instant fromInclusive,
            @Param("toExclusive") Instant toExclusive
    );

    @Query(
            value = """
                    SELECT p.*
                    FROM payledger.posting p
                    JOIN payledger.journal_entry je ON je.id = p.journal_id
                    WHERE p.account_id = :accountId
                      AND je.posted_at >= :fromInclusive
                      AND je.posted_at < :toExclusive
                      AND (:journalType = '' OR je.type = :journalType)
                      AND (:direction = '' OR p.direction = :direction)
                    ORDER BY je.posted_at DESC, p.id DESC
                    """,
            countQuery = """
                    SELECT COUNT(*)
                    FROM payledger.posting p
                    JOIN payledger.journal_entry je ON je.id = p.journal_id
                    WHERE p.account_id = :accountId
                      AND je.posted_at >= :fromInclusive
                      AND je.posted_at < :toExclusive
                      AND (:journalType = '' OR je.type = :journalType)
                      AND (:direction = '' OR p.direction = :direction)
                    """,
            nativeQuery = true
    )
    Page<Posting> findStatementPostingsDesc(
            @Param("accountId") Long accountId,
            @Param("fromInclusive") Instant fromInclusive,
            @Param("toExclusive") Instant toExclusive,
            @Param("journalType") String journalType,
            @Param("direction") String direction,
            Pageable pageable
    );

    @Query(
            value = """
                    SELECT p.*
                    FROM payledger.posting p
                    JOIN payledger.journal_entry je ON je.id = p.journal_id
                    WHERE p.account_id = :accountId
                      AND je.posted_at >= :fromInclusive
                      AND je.posted_at < :toExclusive
                      AND (:journalType = '' OR je.type = :journalType)
                      AND (:direction = '' OR p.direction = :direction)
                    ORDER BY je.posted_at ASC, p.id ASC
                    """,
            countQuery = """
                    SELECT COUNT(*)
                    FROM payledger.posting p
                    JOIN payledger.journal_entry je ON je.id = p.journal_id
                    WHERE p.account_id = :accountId
                      AND je.posted_at >= :fromInclusive
                      AND je.posted_at < :toExclusive
                      AND (:journalType = '' OR je.type = :journalType)
                      AND (:direction = '' OR p.direction = :direction)
                    """,
            nativeQuery = true
    )
    Page<Posting> findStatementPostingsAsc(
            @Param("accountId") Long accountId,
            @Param("fromInclusive") Instant fromInclusive,
            @Param("toExclusive") Instant toExclusive,
            @Param("journalType") String journalType,
            @Param("direction") String direction,
            Pageable pageable
    );

    @Query(
            value = """
                    SELECT p.*
                    FROM payledger.posting p
                    JOIN payledger.journal_entry je ON je.id = p.journal_id
                    WHERE p.account_id = :accountId
                      AND je.posted_at >= :fromInclusive
                      AND je.posted_at < :toExclusive
                    ORDER BY je.posted_at ASC, p.id ASC
                    """,
            nativeQuery = true
    )
    List<Posting> findAllStatementPostingsAsc(
            @Param("accountId") Long accountId,
            @Param("fromInclusive") Instant fromInclusive,
            @Param("toExclusive") Instant toExclusive
    );

    @Query(
            value = """
                    SELECT t.posting_id AS postingId, t.balance_after AS balanceAfter
                    FROM (
                        SELECT p.id AS posting_id,
                               SUM(CASE WHEN p.direction = a.normal_side THEN p.amount ELSE -p.amount END)
                                 OVER (ORDER BY je.posted_at ASC, p.id ASC) AS balance_after
                        FROM payledger.posting p
                        JOIN payledger.journal_entry je ON je.id = p.journal_id
                        JOIN payledger.account a ON a.id = p.account_id
                        WHERE p.account_id = :accountId
                    ) t
                    WHERE t.posting_id IN (:postingIds)
                    """,
            nativeQuery = true
    )
    List<PostingBalanceProjection> findRunningBalancesForPostings(
            @Param("accountId") Long accountId,
            @Param("postingIds") Collection<Long> postingIds
    );

    interface PostingBalanceProjection {
        Long getPostingId();

        Long getBalanceAfter();
    }

    interface StatementPeriodAggregate {
        Long getTotalCredits();

        Long getTotalDebits();

        Long getTotalCount();
    }
}
