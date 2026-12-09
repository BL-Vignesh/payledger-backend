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
import org.hibernate.annotations.Generated;
import org.hibernate.generator.EventType;

import java.time.Instant;
import java.util.UUID;

/**
 * P2P and Merchant saga transfer record mapped to {@code payledger.transfer}.
 */
@Entity
@Table(name = "transfer", schema = "payledger")
@Getter
@Setter
@NoArgsConstructor
public class Transfer {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Generated(event = EventType.INSERT)
    @Column(name = "transfer_no", insertable = false, updatable = false)
    private Long transferNo;

    @Column(name = "type", nullable = false, columnDefinition = "text")
    private String type = "P2P";

    @Column(name = "from_account_id", nullable = false)
    private Long fromAccountId;

    @Column(name = "to_account_id", nullable = false)
    private Long toAccountId;

    @Column(name = "amount", nullable = false)
    private Long amount;

    @Column(name = "fee", nullable = false)
    private Long fee = 0L;

    @Column(name = "note", columnDefinition = "text")
    private String note;

    @Column(name = "status", nullable = false, columnDefinition = "text")
    private String status = "INITIATED";

    @Column(name = "saga_step", nullable = false, columnDefinition = "text")
    private String sagaStep = "VALIDATE";

    @Column(name = "fail_reason", columnDefinition = "text")
    private String failReason;

    @Column(name = "fraud_score")
    private Integer fraudScore;

    @Column(name = "idempotency_key", nullable = false, unique = true)
    private UUID idempotencyKey;

    @Column(name = "hold_id")
    private Long holdId;

    @Column(name = "journal_id")
    private Long journalId;

    @Column(name = "initiated_by", nullable = false)
    private Long initiatedBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    @Column(name = "version", nullable = false)
    private Long version = 0L;

    public static Transfer initiate(
            String type,
            Long fromAccountId,
            Long toAccountId,
            long amountPaise,
            long feePaise,
            String note,
            UUID idempotencyKey,
            Long initiatedBy
    ) {
        Transfer transfer = new Transfer();
        transfer.setType(type);
        transfer.setFromAccountId(fromAccountId);
        transfer.setToAccountId(toAccountId);
        transfer.setAmount(amountPaise);
        transfer.setFee(feePaise);
        transfer.setNote(note);
        transfer.setStatus("INITIATED");
        transfer.setSagaStep("VALIDATE");
        transfer.setIdempotencyKey(idempotencyKey);
        transfer.setInitiatedBy(initiatedBy);
        return transfer;
    }

    public static Transfer initiateP2p(
            Long fromAccountId,
            Long toAccountId,
            long amountPaise,
            String note,
            UUID idempotencyKey,
            Long initiatedBy
    ) {
        return initiate("P2P", fromAccountId, toAccountId, amountPaise, 0L, note, idempotencyKey, initiatedBy);
    }

    public void markHeld(Long holdId) {
        this.holdId = holdId;
        this.status = "HELD";
        this.sagaStep = "HOLD";
    }

    public void markUnderReview(int score) {
        this.fraudScore = score;
        this.sagaStep = "SCORE";
        this.status = "UNDER_REVIEW";
    }

    public void markCompleted(Long journalId) {
        this.status = "COMPLETED";
        this.sagaStep = "DONE";
        this.journalId = journalId;
    }

    @PrePersist
    void onCreate() {
        Instant now = Instant.now();
        if (this.type == null) {
            this.type = "P2P";
        }
        if (this.fee == null) {
            this.fee = 0L;
        }
        if (this.status == null) {
            this.status = "INITIATED";
        }
        if (this.sagaStep == null) {
            this.sagaStep = "VALIDATE";
        }
        if (this.version == null) {
            this.version = 0L;
        }
        if (this.createdAt == null) {
            this.createdAt = now;
        }
        this.updatedAt = now;
    }

    @PreUpdate
    void onUpdate() {
        this.updatedAt = Instant.now();
    }
}
