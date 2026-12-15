package com.bridgelabz.payledger.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;

/**
 * Execution trail for each step in a transfer saga mapped to {@code payledger.saga_step_log}.
 */
@Entity
@Table(name = "saga_step_log", schema = "payledger")
@Getter
@Setter
@NoArgsConstructor
public class SagaStepLog {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "transfer_id", nullable = false)
    private Long transferId;

    @Column(name = "step", nullable = false, columnDefinition = "text")
    private String step;

    @Column(name = "outcome", nullable = false, columnDefinition = "text")
    private String outcome;

    @Column(name = "detail", columnDefinition = "text")
    private String detail;

    @Column(name = "at", nullable = false, updatable = false)
    private Instant at;

    public static SagaStepLog of(Long transferId, String step, String outcome, String detail) {
        SagaStepLog entry = new SagaStepLog();
        entry.setTransferId(transferId);
        entry.setStep(step);
        entry.setOutcome(outcome);
        entry.setDetail(detail);
        return entry;
    }

    @PrePersist
    void onCreate() {
        if (this.at == null) {
            this.at = Instant.now();
        }
    }
}
