package com.bridgelabz.payledger.controller;

import com.bridgelabz.payledger.dto.P2pRecipientResponse;
import com.bridgelabz.payledger.dto.SendMoneyRequest;
import com.bridgelabz.payledger.dto.SendMoneyResponse;
import com.bridgelabz.payledger.security.CurrentUser;
import com.bridgelabz.payledger.security.KeycloakSecurityProperties;
import com.bridgelabz.payledger.service.TransferService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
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
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Customer P2P transfer initiation and recipient directory endpoints.
 */
@RestController
@RequestMapping("/api/v1/transfers")
@Tag(name = "Transfers", description = "Customer P2P & Merchant QR transfers and recipient directory")
@SecurityRequirement(name = "bearerAuth")
public class TransferController {

    private final TransferService transferService;
    private final KeycloakSecurityProperties securityProperties;

    public TransferController(
            TransferService transferService,
            KeycloakSecurityProperties securityProperties
    ) {
        this.transferService = transferService;
        this.securityProperties = securityProperties;
    }

    @Operation(
            summary = "List P2P recipients",
            description = "Returns active PayLedger customer/merchant wallet recipients excluding the authenticated user, along with recent-payee status."
    )
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Active P2P recipients returned"),
            @ApiResponse(responseCode = "401", description = "Missing or invalid Bearer access token", content = @Content),
            @ApiResponse(responseCode = "403", description = "Caller lacks CUSTOMER or MERCHANT role in customer realm", content = @Content)
    })
    @GetMapping("/recipients")
    public ResponseEntity<List<P2pRecipientResponse>> listRecipients(Authentication authentication) {
        CurrentUser user = CurrentUser.from(authentication, securityProperties);
        return ResponseEntity.ok(transferService.getP2pRecipients(user));
    }

    @Operation(
            summary = "Execute P2P or Merchant QR transfer",
            description = "Executes an idempotent wallet transfer (P2P or MERCHANT): validates limits & configured BCrypt App PIN, places an active hold, runs fraud scoring (holds first-time P2P transfers > INR 10,000 for review; computes MDR fee splits for MERCHANT payments), and posts balanced double-entry debit/credit postings."
    )
    @ApiResponses({
            @ApiResponse(
                    responseCode = "200",
                    description = "Transfer completed (COMPLETED), held for fraud review (UNDER_REVIEW), or idempotently replayed",
                    content = @Content(schema = @Schema(implementation = SendMoneyResponse.class))
            ),
            @ApiResponse(responseCode = "400", description = "Invalid PIN, insufficient available balance, KYC/limit check failed, or invalid Idempotency-Key", content = @Content),
            @ApiResponse(responseCode = "401", description = "Missing or invalid Bearer access token", content = @Content),
            @ApiResponse(responseCode = "403", description = "Caller lacks CUSTOMER or MERCHANT role in customer realm", content = @Content),
            @ApiResponse(responseCode = "404", description = "Recipient not found", content = @Content)
    })
    @PostMapping
    public ResponseEntity<SendMoneyResponse> sendMoney(
            @Parameter(
                    description = "Client-generated UUID for safe idempotent retries",
                    example = "11111111-1111-1111-1111-111111111111"
            )
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody SendMoneyRequest request,
            Authentication authentication
    ) {
        CurrentUser user = CurrentUser.from(authentication, securityProperties);
        return ResponseEntity.ok(transferService.sendMoneyP2p(user, idempotencyKey, request));
    }
}
