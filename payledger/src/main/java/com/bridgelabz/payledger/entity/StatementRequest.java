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
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.time.LocalDate;

/**
 * Generated PDF/CSV account statement audit record mapped to {@code payledger.statement_request}.
 */
@Entity
@Table(name = "statement_request", schema = "payledger")
@Getter
@Setter
@NoArgsConstructor
public class StatementRequest {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "account_id", nullable = false)
    private Long accountId;

    @Column(name = "period_from", nullable = false)
    private LocalDate periodFrom;

    @Column(name = "period_to", nullable = false)
    private LocalDate periodTo;

    @Column(name = "format", nullable = false, columnDefinition = "text")
    private String format;

    @Column(name = "status", nullable = false, columnDefinition = "text")
    private String status = "REQUESTED";

    @Column(name = "storage_key", columnDefinition = "text")
    private String storageKey;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "checksum_sha256", length = 64, columnDefinition = "char(64)")
    private String checksumSha256;

    @Column(name = "error", columnDefinition = "text")
    private String error;

    @Column(name = "requested_at", nullable = false, updatable = false)
    private Instant requestedAt;

    @Column(name = "completed_at")
    private Instant completedAt;

    public static StatementRequest initiate(
            Long userId,
            Long accountId,
            LocalDate periodFrom,
            LocalDate periodTo,
            String format
    ) {
        StatementRequest req = new StatementRequest();
        req.setUserId(userId);
        req.setAccountId(accountId);
        req.setPeriodFrom(periodFrom);
        req.setPeriodTo(periodTo);
        req.setFormat(format);
        req.setStatus("GENERATING");
        return req;
    }

    public void markReady(String storageKey, String checksumSha256) {
        this.status = "READY";
        this.storageKey = storageKey;
        this.checksumSha256 = checksumSha256;
        this.error = null;
        this.completedAt = Instant.now();
    }

    public void markFailed(String error) {
        this.status = "FAILED";
        this.error = error;
        this.completedAt = Instant.now();
    }

    @PrePersist
    void onCreate() {
        if (this.status == null) {
            this.status = "REQUESTED";
        }
        if (this.requestedAt == null) {
            this.requestedAt = Instant.now();
        }
    }
}
