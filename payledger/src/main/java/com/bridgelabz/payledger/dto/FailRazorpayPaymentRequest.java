package com.bridgelabz.payledger.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * Payload sent when a Razorpay Checkout attempt fails or is cancelled by the user.
 */
public record FailRazorpayPaymentRequest(
        @NotBlank(message = "razorpayOrderId is required")
        String razorpayOrderId,
        String reason
) {
}