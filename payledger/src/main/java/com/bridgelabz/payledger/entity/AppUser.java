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

import java.time.Instant;

/**
 * PayLedger user entity mapped to the existing {@code payledger.app_user} table.
 * <p>
 * Stores profile, tier, KYC, and Keycloak linkage metadata. Login passwords are never
 * stored in PostgreSQL; Keycloak manages authentication and credentials.
 */
@Entity
@Table(name = "app_user", schema = "payledger")
@Getter
@Setter
@NoArgsConstructor
public class AppUser {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "mobile", unique = true, length = 10)
    private String mobile;

    @Column(name = "name", nullable = false, columnDefinition = "text")
    private String name;

    @Column(name = "email", columnDefinition = "text")
    private String email;

    @Column(name = "tier_code", nullable = false, columnDefinition = "text")
    private String tierCode = "BASIC";

    @Column(name = "kyc_status", nullable = false, columnDefinition = "text")
    private String kycStatus = "NOT_STARTED";

    @Column(name = "status", nullable = false, columnDefinition = "text")
    private String status = "ACTIVE";

    @Column(name = "pin_hash", columnDefinition = "text")
    private String pinHash;

    @Column(name = "keycloak_user_id", unique = true, length = 64)
    private String keycloakUserId;

    @Column(name = "username", unique = true, length = 64)
    private String username;

    @Column(name = "realm_name", nullable = false, length = 64)
    private String realmName = "payledger-customer";

    @Column(name = "role", nullable = false, length = 32)
    private String role = "CUSTOMER";

    @Column(name = "last_login_at")
    private Instant lastLoginAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    @Column(name = "version", nullable = false)
    private Long version = 0L;

    @PrePersist
    void onCreate() {
        Instant now = Instant.now();
        if (this.tierCode == null) {
            this.tierCode = "BASIC";
        }
        if (this.kycStatus == null) {
            this.kycStatus = "NOT_STARTED";
        }
        if (this.status == null) {
            this.status = "ACTIVE";
        }
        if (this.realmName == null) {
            this.realmName = "payledger-customer";
        }
        if (this.role == null) {
            this.role = "CUSTOMER";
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
