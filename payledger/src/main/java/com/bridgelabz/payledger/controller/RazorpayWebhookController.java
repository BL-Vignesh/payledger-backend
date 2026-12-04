package com.bridgelabz.payledger.controller;

import com.bridgelabz.payledger.dto.RazorpayWebhookResponse;
import com.bridgelabz.payledger.service.WalletLedgerService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Signed webhook endpoint for asynchronous Razorpay payment notifications.
 */
@RestController
@RequestMapping("/api/v1/webhooks/razorpay")
@Tag(name = "Webhooks", description = "Signed gateway webhook receivers")
public class RazorpayWebhookController {

    private final WalletLedgerService walletLedgerService;

    public RazorpayWebhookController(WalletLedgerService walletLedgerService) {
        this.walletLedgerService = walletLedgerService;
    }

    @Operation(summary = "Receive Razorpay webhook", description = "Verifies X-Razorpay-Signature, logs raw webhook payload, and idempotently captures payment.captured events.")
    @PostMapping
    public ResponseEntity<RazorpayWebhookResponse> handleRazorpayWebhook(
            @RequestBody String rawBody,
            @RequestHeader(value = "X-Razorpay-Signature", required = false) String signature,
            @RequestHeader(value = "X-Razorpay-Event-Id", required = false) String eventId
    ) {
        RazorpayWebhookResponse response = walletLedgerService.handleWebhook(rawBody, signature, eventId);
        if (!response.signatureVerified()) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(response);
        }
        return ResponseEntity.ok(response);
    }
}
