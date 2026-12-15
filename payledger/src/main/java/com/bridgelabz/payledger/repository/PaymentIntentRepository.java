package com.bridgelabz.payledger.repository;

import com.bridgelabz.payledger.entity.PaymentIntent;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Persistence operations for {@code payledger.payment_intent}.
 */
public interface PaymentIntentRepository extends JpaRepository<PaymentIntent, Long> {

    Optional<PaymentIntent> findByGatewayOrderId(String gatewayOrderId);

    Optional<PaymentIntent> findByGatewayPaymentId(String gatewayPaymentId);

    Optional<PaymentIntent> findByIdempotencyKey(UUID idempotencyKey);

    List<PaymentIntent> findByUserIdOrderByCreatedAtDesc(Long userId);
}