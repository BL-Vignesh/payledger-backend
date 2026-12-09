package com.bridgelabz.payledger.controller;

import com.bridgelabz.payledger.dto.CreateRazorpayOrderRequest;
import com.bridgelabz.payledger.dto.FailRazorpayPaymentRequest;
import com.bridgelabz.payledger.dto.RazorpayOrderResponse;
import com.bridgelabz.payledger.dto.VerifyRazorpayPaymentRequest;
import com.bridgelabz.payledger.dto.VerifyRazorpayPaymentResponse;
import com.bridgelabz.payledger.security.CurrentUser;
import com.bridgelabz.payledger.security.KeycloakSecurityProperties;
import com.bridgelabz.payledger.service.WalletLedgerService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Razorpay Test Mode order creation, HMAC signature verification, and failure recording endpoints.
 */
@RestController
@RequestMapping("/api/v1/payments/razorpay")
@Tag(name = "Razorpay Payments", description = "Razorpay Test Mode wallet top-up orders and payment verification")
@SecurityRequirement(name = "bearerAuth")
public class RazorpayPaymentController {

    private final WalletLedgerService walletLedgerService;
    private final KeycloakSecurityProperties securityProperties;

    public RazorpayPaymentController(
            WalletLedgerService walletLedgerService,
            KeycloakSecurityProperties securityProperties
    ) {
        this.walletLedgerService = walletLedgerService;
        this.securityProperties = securityProperties;
    }

    @Operation(summary = "Create Razorpay top-up order", description = "Creates a Razorpay Test Mode order and persists a CREATED payment_intent row.")
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "Razorpay order created"),
            @ApiResponse(responseCode = "400", description = "Invalid top-up amount or monthly/balance cap exceeded", content = @Content),
            @ApiResponse(responseCode = "401", description = "Missing or invalid Bearer access token", content = @Content)
    })
    @PostMapping("/orders")
    public ResponseEntity<RazorpayOrderResponse> createOrder(
            @Valid @RequestBody CreateRazorpayOrderRequest request,
            Authentication authentication
    ) {
        CurrentUser user = CurrentUser.from(authentication, securityProperties);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(walletLedgerService.createRazorpayOrder(user, request));
    }

    @Operation(summary = "Verify Razorpay payment & credit wallet", description = "Verifies Razorpay HMAC-SHA256 signature and posts a balanced TOPUP journal entry idempotently.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Payment verified and wallet credited"),
            @ApiResponse(responseCode = "400", description = "Invalid Razorpay signature or mismatched order", content = @Content),
            @ApiResponse(responseCode = "401", description = "Missing or invalid Bearer access token", content = @Content)
    })
    @PostMapping("/verify")
    public ResponseEntity<VerifyRazorpayPaymentResponse> verifyPayment(
            @Valid @RequestBody VerifyRazorpayPaymentRequest request,
            Authentication authentication
    ) {
        CurrentUser user = CurrentUser.from(authentication, securityProperties);
        return ResponseEntity.ok(walletLedgerService.verifyAndCapturePayment(user, request));
    }

    @Operation(summary = "Record failed/cancelled Razorpay payment", description = "Marks a pending Razorpay payment_intent as FAILED without posting to the ledger.")
    @ApiResponses({
            @ApiResponse(responseCode = "204", description = "Failure recorded"),
            @ApiResponse(responseCode = "401", description = "Missing or invalid Bearer access token", content = @Content)
    })
    @PostMapping("/fail")
    public ResponseEntity<Void> recordFailure(
            @Valid @RequestBody FailRazorpayPaymentRequest request,
            Authentication authentication
    ) {
        CurrentUser user = CurrentUser.from(authentication, securityProperties);
        walletLedgerService.recordFailedPayment(user, request);
        return ResponseEntity.noContent().build();
    }
}
