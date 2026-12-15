package com.bridgelabz.payledger.repository;

import com.bridgelabz.payledger.entity.Hold;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;

/**
 * Persistence operations for {@code payledger.hold}.
 */
public interface HoldRepository extends JpaRepository<Hold, Long> {

    @Query(
            value = """
                    SELECT COALESCE(SUM(amount), 0)
                    FROM payledger.hold
                    WHERE account_id = :accountId
                      AND status = 'ACTIVE'
                      AND expires_at > :now
                    """,
            nativeQuery = true
    )
    Long sumActiveHeldAmountByAccountId(@Param("accountId") Long accountId, @Param("now") Instant now);
}
