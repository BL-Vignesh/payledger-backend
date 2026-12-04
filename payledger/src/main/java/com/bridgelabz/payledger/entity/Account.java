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
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;

/**
 * Ledger account mapped to {@code payledger.account}.
 */
@Entity
@Table(name = "account", schema = "payledger")
@Getter
@Setter
@NoArgsConstructor
public class Account {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "account_no", nullable = false, unique = true, columnDefinition = "text")
    private String accountNo;

    @Column(name = "owner_type", nullable = false, columnDefinition = "text")
    private String ownerType;

    @Column(name = "owner_id")
    private Long ownerId;

    @Column(name = "type", nullable = false, columnDefinition = "text")
    private String type;

    @Column(name = "name", nullable = false, columnDefinition = "text")
    private String name;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "currency", nullable = false, length = 3, columnDefinition = "char(3)")
    private String currency = "INR";

    @Column(name = "normal_side", nullable = false, columnDefinition = "text")
    private String normalSide = "CREDIT";

    @Column(name = "allow_negative", nullable = false)
    private Boolean allowNegative = false;

    @Column(name = "status", nullable = false, columnDefinition = "text")
    private String status = "ACTIVE";

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Version
    @Column(name = "version", nullable = false)
    private Long version = 0L;

    @PrePersist
    void onCreate() {
        if (this.currency == null) {
            this.currency = "INR";
        }
        if (this.normalSide == null) {
            this.normalSide = "CREDIT";
        }
        if (this.allowNegative == null) {
            this.allowNegative = false;
        }
        if (this.status == null) {
            this.status = "ACTIVE";
        }
        if (this.version == null) {
            this.version = 0L;
        }
        this.createdAt = Instant.now();
    }
}