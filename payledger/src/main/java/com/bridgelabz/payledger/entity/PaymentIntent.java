package com.bridgelabz.payledger.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.hibernate.annotations.Generated;
import org.hibernate.generator.EventType;

import java.time.Instant;
import java.util.UUID;

/**
 * Gateway payment intent mapped to {@code payledger.payment_intent}.
 */
@Entity
@Table(name = "payment_intent", schema = "payledger")
@Getter
@Setter
@NoArgsConstructor
public class PaymentIntent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "wallet_account_id", nullable = false)
    private Long walletAccountId;

    @Column(name = "amount", nullable = false)
    private Long amount;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "currency", nullable = false, length = 3, columnDefinition = "char(3)")
    private String currency = "INR";

    @Column(name = "gateway", nullable = false, columnDefinition = "text")
    private String gateway = "RAZORPAY";

    @Column(name = "gateway_order_id", unique = true, columnDefinition = "text")
    private String gatewayOrderId;

    @Column(name = "gateway_payment_id", unique = true, columnDefinition = "text")
    private String gatewayPaymentId;

    @Column(name = "status", nullable = false, columnDefinition = "text")
    private String status = "CREATED";

    @Column(name = "failure_reason", columnDefinition = "text")
    private String failureReason;

    @Column(name = "idempotency_key", nullable = false, unique = true)
    private UUID idempotencyKey;

    @Column(name = "journal_id")
    private Long journalId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    @Column(name = "version", nullable = false)
    private Long version = 0L;

    @Generated(event = EventType.INSERT)
    @Column(name = "transaction_no", insertable = false, updatable = false)
    private Long transactionNo;

    @PrePersist
    void onCreate() {
        Instant now = Instant.now();
        if (this.currency == null) {
            this.currency = "INR";
        }
        if (this.gateway == null) {
            this.gateway = "RAZORPAY";
        }
        if (this.status == null) {
            this.status = "CREATED";
        }
        if (this.version == null) {
            this.version = 0L;
        }
        this.createdAt = now;
        this.updatedAt = now;
    }

    @PreUpdate
    void onUpdate() {
        this.updatedAt = Instant.now();
    }
}
