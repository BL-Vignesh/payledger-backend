package com.bridgelabz.payledger.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

/**
 * Funds reservation mapped to {@code payledger.hold}.
 */
@Entity
@Table(name = "hold", schema = "payledger")
@Getter
@Setter
@NoArgsConstructor
public class Hold {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "account_id", nullable = false)
    private Long accountId;

    @Column(name = "amount", nullable = false)
    private Long amount;

    @Column(name = "reason_type", nullable = false, columnDefinition = "text")
    private String reasonType;

    @Column(name = "reason_id", nullable = false)
    private Long reasonId;

    @Column(name = "status", nullable = false, columnDefinition = "text")
    private String status = "ACTIVE";

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "closed_at")
    private Instant closedAt;

    @Version
    @Column(name = "version", nullable = false)
    private Long version = 0L;

    public static Hold activeForTransfer(Long accountId, Long transferId, long amountPaise, Instant expiresAt) {
        Hold hold = new Hold();
        hold.setAccountId(accountId);
        hold.setAmount(amountPaise);
        hold.setReasonType("TRANSFER");
        hold.setReasonId(transferId);
        hold.setStatus("ACTIVE");
        hold.setExpiresAt(expiresAt);
        return hold;
    }

    public void capture() {
        this.status = "CAPTURED";
        this.closedAt = Instant.now();
    }

    @PrePersist
    void onCreate() {
        Instant now = Instant.now();
        if (this.status == null) {
            this.status = "ACTIVE";
        }
        if (this.expiresAt == null) {
            this.expiresAt = now.plus(15, ChronoUnit.MINUTES);
        }
        if (this.createdAt == null) {
            this.createdAt = now;
        }
        if (this.version == null) {
            this.version = 0L;
        }
    }
}
