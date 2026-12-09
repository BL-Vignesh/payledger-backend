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
 * Active merchant profile mapped to {@code payledger.merchant}.
 */
@Entity
@Table(name = "merchant", schema = "payledger")
@Getter
@Setter
@NoArgsConstructor
public class Merchant {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "owner_user_id", nullable = false)
    private Long ownerUserId;

    @Column(name = "name", nullable = false, columnDefinition = "text")
    private String name;

    @Column(name = "category", nullable = false, columnDefinition = "text")
    private String category;

    @Column(name = "mdr_bps", nullable = false)
    private Integer mdrBps = 0;

    @Column(name = "status", nullable = false, columnDefinition = "text")
    private String status = "ACTIVE";

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    @Column(name = "version", nullable = false)
    private Long version = 0L;

    public static Merchant active(Long ownerUserId, String name, String category, int mdrBps) {
        Merchant merchant = new Merchant();
        merchant.setOwnerUserId(ownerUserId);
        merchant.setName(name);
        merchant.setCategory(category);
        merchant.setMdrBps(mdrBps);
        merchant.setStatus("ACTIVE");
        return merchant;
    }

    @PrePersist
    void onCreate() {
        Instant now = Instant.now();
        if (this.mdrBps == null) {
            this.mdrBps = 0;
        }
        if (this.status == null) {
            this.status = "ACTIVE";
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
