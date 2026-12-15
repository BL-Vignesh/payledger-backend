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
 * Merchant QR payment payload mapped to {@code payledger.merchant_qr}.
 */
@Entity
@Table(name = "merchant_qr", schema = "payledger")
@Getter
@Setter
@NoArgsConstructor
public class MerchantQr {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "merchant_id", nullable = false)
    private Long merchantId;

    @Column(name = "qr_payload", nullable = false, unique = true, columnDefinition = "text")
    private String qrPayload;

    @Column(name = "fixed_amount")
    private Long fixedAmount;

    @Column(name = "active", nullable = false)
    private Boolean active = true;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    public static MerchantQr activeFor(Long merchantId, String qrPayload) {
        MerchantQr qr = new MerchantQr();
        qr.setMerchantId(merchantId);
        qr.setQrPayload(qrPayload);
        qr.setActive(true);
        return qr;
    }

    @PrePersist
    void onCreate() {
        if (this.active == null) {
            this.active = true;
        }
        if (this.createdAt == null) {
            this.createdAt = Instant.now();
        }
    }
}
