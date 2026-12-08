package com.bridgelabz.payledger.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.io.Serializable;
import java.time.Instant;

/**
 * Previously paid recipient account mapped to {@code payledger.known_payee}.
 */
@Entity
@Table(name = "known_payee", schema = "payledger")
@IdClass(KnownPayee.KnownPayeeId.class)
@Getter
@Setter
@NoArgsConstructor
public class KnownPayee {

    @Id
    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Id
    @Column(name = "payee_account_id", nullable = false)
    private Long payeeAccountId;

    @Column(name = "first_paid_at", nullable = false, updatable = false)
    private Instant firstPaidAt;

    @Column(name = "last_paid_at", nullable = false)
    private Instant lastPaidAt;

    @Column(name = "pay_count", nullable = false)
    private Integer payCount = 1;

    public static KnownPayee create(Long userId, Long payeeAccountId) {
        KnownPayee payee = new KnownPayee();
        payee.setUserId(userId);
        payee.setPayeeAccountId(payeeAccountId);
        payee.setPayCount(0);
        return payee;
    }

    public void recordPayment() {
        this.lastPaidAt = Instant.now();
        this.payCount = (this.payCount != null ? this.payCount : 0) + 1;
    }

    @PrePersist
    void onCreate() {
        Instant now = Instant.now();
        if (this.firstPaidAt == null) {
            this.firstPaidAt = now;
        }
        if (this.lastPaidAt == null) {
            this.lastPaidAt = now;
        }
        if (this.payCount == null) {
            this.payCount = 1;
        }
    }

    @Getter
    @Setter
    @NoArgsConstructor
    @AllArgsConstructor
    @EqualsAndHashCode
    public static class KnownPayeeId implements Serializable {
        private Long userId;
        private Long payeeAccountId;
    }
}
