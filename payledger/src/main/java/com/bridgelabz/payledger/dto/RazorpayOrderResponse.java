package com.bridgelabz.payledger.dto;

import java.util.UUID;

/**
 * Razorpay order details returned to the frontend so Razorpay Checkout can open.
 * Only the public {@code keyId} is returned; {@code keySecret} never leaves the backend.
 */
public record RazorpayOrderResponse(
        Long paymentIntentId,
        String orderId,
        long amountPaise,
        String currency,
        String keyId,
        String status,
        UUID idempotencyKey,
        String customerName,
        String customerEmail,
        String customerMobile
) {
}
