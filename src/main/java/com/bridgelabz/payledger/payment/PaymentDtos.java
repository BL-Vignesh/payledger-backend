package com.bridgelabz.payledger.payment;

import com.bridgelabz.payledger.wallet.WalletDtos.WalletSummaryDto;
import com.bridgelabz.payledger.wallet.WalletDtos.WalletTransactionDto;
import jakarta.validation.constraints.Min;

public final class PaymentDtos {

    private PaymentDtos() {
    }

    public record CreateOrderRequest(
            @Min(value = 10000, message = "Minimum top-up amount is ₹100 (10000 paise)")
            long amountPaise
    ) {
    }

    public record CreateOrderResponse(
            String orderId,
            long amountPaise,
            String currency,
            String keyId,
            boolean liveGateway
    ) {
    }

    public record TopupRequest(
            @Min(value = 10000, message = "Minimum top-up amount is ₹100 (10000 paise)")
            long amountPaise,
            String orderId,
            String paymentId,
            String razorpaySignature
    ) {
    }

    public record TopupResponse(
            WalletSummaryDto summary,
            WalletTransactionDto transaction
    ) {
    }

    public record WebhookResponse(
            String status,
            String eventId,
            String message
    ) {
    }
}
