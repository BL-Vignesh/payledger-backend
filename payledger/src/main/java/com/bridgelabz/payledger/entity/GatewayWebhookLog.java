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
 * Signed gateway webhook audit and idempotency log mapped to {@code payledger.gateway_webhook_log}.
 */
@Entity
@Table(name = "gateway_webhook_log", schema = "payledger")
@Getter
@Setter
@NoArgsConstructor
public class GatewayWebhookLog {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "gateway", nullable = false, columnDefinition = "text")
    private String gateway;

    @Column(name = "gateway_event_id", columnDefinition = "text")
    private String gatewayEventId;

    @Column(name = "event_type", columnDefinition = "text")
    private String eventType;

    @Column(name = "payment_intent_id")
    private Long paymentIntentId;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "payload", columnDefinition = "jsonb")
    private String payload;

    @Column(name = "raw_body", nullable = false, columnDefinition = "text")
    private String rawBody;

    @Column(name = "signature_ok", nullable = false)
    private Boolean signatureOk;

    @Column(name = "received_at", nullable = false, updatable = false)
    private Instant receivedAt;

    @Column(name = "processed_at")
    private Instant processedAt;

    @Column(name = "process_result", columnDefinition = "text")
    private String processResult;

    @PrePersist
    void onCreate() {
        if (this.receivedAt == null) {
            this.receivedAt = Instant.now();
        }
    }
}