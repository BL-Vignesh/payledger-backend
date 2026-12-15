package com.bridgelabz.payledger.controller;

import com.bridgelabz.payledger.dto.RazorpayWebhookResponse;
import com.bridgelabz.payledger.service.WalletLedgerService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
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
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Webhook processed"),
            @ApiResponse(responseCode = "401", description = "Invalid X-Razorpay-Signature", content = @Content)
    })
    @PostMapping
    public ResponseEntity<RazorpayWebhookResponse> handleRazorpayWebhook(
            @RequestBody String rawBody,
            @Parameter(description = "Razorpay HMAC-SHA256 webhook signature header")
            @RequestHeader(value = "X-Razorpay-Signature", required = false) String signature,
            @Parameter(description = "Unique Razorpay webhook event ID")
            @RequestHeader(value = "X-Razorpay-Event-Id", required = false) String eventId
    ) {
        RazorpayWebhookResponse response = walletLedgerService.handleWebhook(rawBody, signature, eventId);
        if (!response.signatureVerified()) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(response);
        }
        return ResponseEntity.ok(response);
    }
}
