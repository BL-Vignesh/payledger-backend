package com.bridgelabz.payledger.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;

/**
 * Current cached ledger account balance maintained by DB posting triggers ({@code payledger.balance_snapshot}).
 */
@Entity
@Table(name = "balance_snapshot", schema = "payledger")
@Getter
@Setter
@NoArgsConstructor
public class BalanceSnapshot {

    @Id
    @Column(name = "account_id")
    private Long accountId;

    @Column(name = "balance", nullable = false)
    private Long balance;

    @Column(name = "last_posting_id")
    private Long lastPostingId;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;
}