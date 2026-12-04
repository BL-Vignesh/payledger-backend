package com.bridgelabz.payledger.repository;

import com.bridgelabz.payledger.entity.BalanceSnapshot;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Persistence operations for {@code payledger.balance_snapshot}.
 */
public interface BalanceSnapshotRepository extends JpaRepository<BalanceSnapshot, Long> {

    @Query(value = "SELECT COALESCE(balance, 0) FROM payledger.balance_snapshot WHERE account_id = :accountId", nativeQuery = true)
    Long findBalanceByAccountId(@Param("accountId") Long accountId);
}
