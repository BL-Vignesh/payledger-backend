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

/**
 * Manual fraud review queue entry mapped to {@code payledger.fraud_case}.
 */
@Entity
@Table(name = "fraud_case", schema = "payledger")
@Getter
@Setter
@NoArgsConstructor
public class FraudCase {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "transfer_id", nullable = false, unique = true)
    private Long transferId;

    @Column(name = "score", nullable = false)
    private Integer score;

    @Column(name = "status", nullable = false, columnDefinition = "text")
    private String status = "OPEN";

    @Column(name = "assignee_id")
    private Long assigneeId;

    @Column(name = "decided_by")
    private Long decidedBy;

    @Column(name = "decided_at")
    private Instant decidedAt;

    @Column(name = "note", columnDefinition = "text")
    private String note;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Version
    @Column(name = "version", nullable = false)
    private Long version = 0L;

    public static FraudCase openForTransfer(Long transferId, int score, String note) {
        FraudCase fraudCase = new FraudCase();
        fraudCase.setTransferId(transferId);
        fraudCase.setScore(score);
        fraudCase.setStatus("OPEN");
        fraudCase.setNote(note);
        return fraudCase;
    }

    @PrePersist
    void onCreate() {
        if (this.status == null) {
            this.status = "OPEN";
        }
        if (this.createdAt == null) {
            this.createdAt = Instant.now();
        }
        if (this.version == null) {
            this.version = 0L;
        }
    }
}
