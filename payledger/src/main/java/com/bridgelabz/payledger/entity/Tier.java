package com.bridgelabz.payledger.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;

/**
 * Wallet KYC tier limits mapped to {@code payledger.tier}.
 */
@Entity
@Table(name = "tier", schema = "payledger")
@Getter
@Setter
@NoArgsConstructor
public class Tier {

    @Id
    @Column(name = "code", nullable = false, columnDefinition = "text")
    private String code;

    @Column(name = "name", nullable = false, columnDefinition = "text")
    private String name;

    @Column(name = "balance_cap", nullable = false)
    private Long balanceCap;

    @Column(name = "monthly_load_limit", nullable = false)
    private Long monthlyLoadLimit;

    @Column(name = "p2p_daily_limit", nullable = false)
    private Long p2pDailyLimit;

    @Column(name = "txn_count_daily", nullable = false)
    private Integer txnCountDaily;

    @Column(name = "p2p_allowed", nullable = false)
    private Boolean p2pAllowed;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    @Column(name = "version", nullable = false)
    private Long version = 0L;
}
