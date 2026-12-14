package com.bridgelabz.payledger.repository;

import com.bridgelabz.payledger.entity.Transfer;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;

public interface AdminTransactionRepository
        extends JpaRepository<Transfer, Long> {

    @Query(value = """
            SELECT
                t.created_at,
                'TXN' || t.transfer_no::text,
                t.type,
                COALESCE(fa.name, 'Unknown'),
                COALESCE(ta.name, 'Unknown'),
                t.amount,
                t.status,
                CASE
                    WHEN je.journal_no IS NOT NULL
                    THEN 'JE-' || je.journal_no::text
                    ELSE NULL
                END
            FROM payledger.transfer t
            LEFT JOIN payledger.account fa
                ON t.from_account_id = fa.id
            LEFT JOIN payledger.account ta
                ON t.to_account_id = ta.id
            LEFT JOIN payledger.journal_entry je
                ON t.journal_id = je.id

            UNION ALL

            SELECT
                pi.created_at,
                COALESCE(
                    NULLIF(pi.gateway_order_id, ''),
                    pi.id::text
                ),
                'Top-up',
                'Gateway',
                COALESCE(a.name, 'Unknown'),
                pi.amount,
                CASE
                    WHEN UPPER(pi.status) = 'CAPTURED'
                    THEN 'COMPLETED'
                    ELSE pi.status
                END,
                CASE
                    WHEN je.journal_no IS NOT NULL
                    THEN 'JE-' || je.journal_no::text
                    ELSE NULL
                END
            FROM payledger.payment_intent pi
            LEFT JOIN payledger.account a
                ON pi.wallet_account_id = a.id
            LEFT JOIN payledger.journal_entry je
                ON pi.journal_id = je.id

            ORDER BY 1 DESC
            """, nativeQuery = true)
    List<Object[]> findAllAdminTransactions();
}