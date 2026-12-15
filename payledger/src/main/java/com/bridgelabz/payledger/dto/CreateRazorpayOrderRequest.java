package com.bridgelabz.payledger.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

import java.util.UUID;

/**
 * Request to create a Razorpay Test Mode top-up order (amount in integer paise).
 */
public record CreateRazorpayOrderRequest(
        @NotNull(message = "Amount in paise is required")
        @Min(value = 1_000, message = "Minimum top-up amount is 1000 paise (INR 10)")
        @Schema(description = "Top-up amount in integer paise (INR 10 = 1000)", example = "1000")
        Long amountPaise,

        @Schema(description = "Optional client idempotency UUID")
        UUID idempotencyKey
) {
}