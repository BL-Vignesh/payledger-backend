package com.bridgelabz.payledger.controller;

import com.bridgelabz.payledger.dto.PinStatusResponse;
import com.bridgelabz.payledger.dto.SetPinRequest;
import com.bridgelabz.payledger.dto.WalletSummaryResponse;
import com.bridgelabz.payledger.dto.WalletTopupRequest;
import com.bridgelabz.payledger.dto.WalletTopupResponse;
import com.bridgelabz.payledger.dto.WalletTransactionResponse;
import com.bridgelabz.payledger.security.CurrentUser;
import com.bridgelabz.payledger.security.KeycloakSecurityProperties;
import com.bridgelabz.payledger.service.AppPinService;
import com.bridgelabz.payledger.service.WalletLedgerService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Customer wallet balance, limits, and ledger transaction history endpoints.
 */
@RestController
@RequestMapping("/api/v1/wallet")
@Tag(name = "Wallet", description = "Customer wallet summary and recent transactions")
@SecurityRequirement(name = "bearerAuth")
public class WalletController {

    private final WalletLedgerService walletLedgerService;
    private final AppPinService appPinService;
    private final KeycloakSecurityProperties securityProperties;

    public WalletController(
            WalletLedgerService walletLedgerService,
            AppPinService appPinService,
            KeycloakSecurityProperties securityProperties
    ) {
        this.walletLedgerService = walletLedgerService;
        this.appPinService = appPinService;
        this.securityProperties = securityProperties;
    }

    @Operation(summary = "Get wallet summary", description = "Returns current wallet balance, tier limits, and status for the authenticated user.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Wallet summary returned"),
            @ApiResponse(responseCode = "401", description = "Missing or invalid Bearer access token", content = @Content),
            @ApiResponse(responseCode = "403", description = "Caller lacks CUSTOMER or MERCHANT role in customer realm", content = @Content)
    })
    @GetMapping
    public ResponseEntity<WalletSummaryResponse> getWallet(Authentication authentication) {
        CurrentUser user = CurrentUser.from(authentication, securityProperties);
        return ResponseEntity.ok(walletLedgerService.getWalletSummary(user));
    }

    @Operation(summary = "Get recent wallet transactions", description = "Returns recent posted ledger transactions for the authenticated user's wallet.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Recent wallet transactions returned"),
            @ApiResponse(responseCode = "401", description = "Missing or invalid Bearer access token", content = @Content),
            @ApiResponse(responseCode = "403", description = "Caller lacks CUSTOMER or MERCHANT role in customer realm", content = @Content)
    })
    @GetMapping("/transactions")
    public ResponseEntity<List<WalletTransactionResponse>> getTransactions(
            @Parameter(description = "Maximum number of recent transactions to return", example = "25")
            @RequestParam(defaultValue = "7") int limit,
            Authentication authentication
    ) {
        CurrentUser user = CurrentUser.from(authentication, securityProperties);
        return ResponseEntity.ok(walletLedgerService.getRecentTransactions(user, limit));
    }

    @Operation(summary = "Top up wallet (Razorpay test mode)", description = "Captures a Razorpay test-mode top-up into the wallet ledger and returns updated summary and transaction.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Wallet topped up"),
            @ApiResponse(responseCode = "400", description = "Invalid amount or limit exceeded", content = @Content),
            @ApiResponse(responseCode = "401", description = "Missing or invalid Bearer access token", content = @Content)
    })
    @PostMapping("/topup")
    public ResponseEntity<WalletTopupResponse> topup(
            @Valid @RequestBody WalletTopupRequest request,
            Authentication authentication
    ) {
        CurrentUser user = CurrentUser.from(authentication, securityProperties);
        return ResponseEntity.ok(walletLedgerService.topupWallet(user, request));
    }

    @Operation(summary = "Upgrade KYC to Full (test mode)", description = "Approves Full KYC on the authenticated user's wallet to unlock P2P transfers and higher limits.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Wallet KYC upgraded to FULL"),
            @ApiResponse(responseCode = "401", description = "Missing or invalid Bearer access token", content = @Content)
    })
    @PostMapping("/kyc/upgrade")
    public ResponseEntity<WalletSummaryResponse> upgradeKyc(Authentication authentication) {
        CurrentUser user = CurrentUser.from(authentication, securityProperties);
        return ResponseEntity.ok(walletLedgerService.upgradeKycToFull(user));
    }

    @Operation(summary = "Get wallet App PIN status", description = "Returns whether the authenticated customer has configured an App PIN.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "App PIN status returned"),
            @ApiResponse(responseCode = "401", description = "Missing or invalid Bearer access token", content = @Content)
    })
    @GetMapping("/pin")
    public ResponseEntity<PinStatusResponse> getPinStatus(Authentication authentication) {
        CurrentUser user = CurrentUser.from(authentication, securityProperties);
        return ResponseEntity.ok(appPinService.getPinStatus(user));
    }

    @Operation(summary = "Set or rotate wallet App PIN", description = "Sets or updates the authenticated user's 4-6 digit transfer confirmation PIN using BCrypt.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "App PIN updated and wallet summary returned"),
            @ApiResponse(responseCode = "400", description = "Invalid PIN format", content = @Content),
            @ApiResponse(responseCode = "401", description = "Missing or invalid Bearer access token", content = @Content)
    })
    @PostMapping("/pin")
    public ResponseEntity<WalletSummaryResponse> setPin(
            @Valid @RequestBody SetPinRequest request,
            Authentication authentication
    ) {
        CurrentUser user = CurrentUser.from(authentication, securityProperties);
        return ResponseEntity.ok(appPinService.setWalletPin(user, request));
    }
}
