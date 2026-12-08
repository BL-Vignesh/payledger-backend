package com.bridgelabz.payledger.user;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.OffsetDateTime;

/**
 * JPA entity mapped to {@code payledger.app_user}.
 * Credentials (passwords) are stored in Keycloak, never in this table.
 */
@Entity
@Table(name = "app_user")
@Getter
@Setter
@NoArgsConstructor
public class AppUser {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 10)
    private String mobile;

    @Column(nullable = false)
    private String name;

    @Column
    private String email;

    @Column(name = "tier_code", nullable = false)
    private String tierCode = "BASIC";

    @Column(name = "kyc_status", nullable = false)
    private String kycStatus = "NOT_STARTED";

    @Column(nullable = false)
    private String status = "ACTIVE";

    @Column(name = "pin_hash")
    private String pinHash;

    @Column(name = "created_at", nullable = false, insertable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false, insertable = false, updatable = false)
    private OffsetDateTime updatedAt;

    @Version
    @Column(nullable = false)
    private Long version = 0L;
}
