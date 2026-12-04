package com.bridgelabz.payledger.repository;

import com.bridgelabz.payledger.entity.GatewayWebhookLog;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

/**
 * Persistence operations for {@code payledger.gateway_webhook_log}.
 */
public interface GatewayWebhookLogRepository extends JpaRepository<GatewayWebhookLog, Long> {

    Optional<GatewayWebhookLog> findByGatewayAndGatewayEventId(String gateway, String gatewayEventId);
}
