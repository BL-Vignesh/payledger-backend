package com.bridgelabz.payledger.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

/**
 * Request payload for {@code POST /api/v1/wallet/topup}.
 */
public record WalletTopupRequest(
        @NotNull(message = "Amount in paise is required")
        @Min(value = 1_000, message = "Minimum top-up amount is 1000 paise (INR 10)")
        @Schema(description = "Top-up amount in integer paise (INR 10 = 1000)", example = "1000")
        Long amountPaise,

        @Schema(description = "Optional Razorpay order ID (auto-created in test mode if omitted)")
        String orderId,

        @Schema(description = "Optional Razorpay payment ID")
        String paymentId
) {
}
