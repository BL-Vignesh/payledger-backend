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

/**
 * Email OTP validation challenge mapped to {@code payledger.pin_otp_challenge}
 * for Change PIN and Forgot PIN workflows.
 */
@Entity
@Table(name = "pin_otp_challenge", schema = "payledger")
@Getter
@Setter
@NoArgsConstructor
public class PinOtpChallenge {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "purpose", nullable = false, columnDefinition = "text")
    private String purpose;

    @Column(name = "email", nullable = false, columnDefinition = "text")
    private String email;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "otp_hash", nullable = false, length = 64, columnDefinition = "char(64)")
    private String otpHash;

    @Column(name = "failed_attempts", nullable = false)
    private int failedAttempts = 0;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "verified_at")
    private Instant verifiedAt;

    @Column(name = "consumed_at")
    private Instant consumedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @PrePersist
    void onCreate() {
        if (this.createdAt == null) {
            this.createdAt = Instant.now();
        }
    }
}
