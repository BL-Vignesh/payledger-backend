package com.bridgelabz.payledger.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * Razorpay Checkout completion payload sent by the frontend for HMAC-SHA256 verification.
 */
public record VerifyRazorpayPaymentRequest(
        @NotBlank(message = "razorpayOrderId is required")
        String razorpayOrderId,

        @NotBlank(message = "razorpayPaymentId is required")
        String razorpayPaymentId,

        @NotBlank(message = "razorpaySignature is required")
        String razorpaySignature
) {
}
