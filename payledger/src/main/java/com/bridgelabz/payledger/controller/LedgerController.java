package com.bridgelabz.payledger.controller;

import com.bridgelabz.payledger.dto.WalletTransactionResponse;
import com.bridgelabz.payledger.security.CurrentUser;
import com.bridgelabz.payledger.security.KeycloakSecurityProperties;
import com.bridgelabz.payledger.service.LedgerQueryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Read-only double-entry journal inspection endpoints with participant-level access checks.
 */
@RestController
@RequestMapping("/api/v1/ledger")
@Tag(name = "Ledger", description = "Double-entry ledger journal queries")
@SecurityRequirement(name = "bearerAuth")
public class LedgerController {

    private final LedgerQueryService ledgerQueryService;
    private final KeycloakSecurityProperties securityProperties;

    public LedgerController(
            LedgerQueryService ledgerQueryService,
            KeycloakSecurityProperties securityProperties
    ) {
        this.ledgerQueryService = ledgerQueryService;
        this.securityProperties = securityProperties;
    }

    @Operation(
            summary = "Get journal entry by code or number",
            description = "Returns the balanced double-entry postings for a journal (e.g., JE-200010). Customer users may view only journals in which their own account participates."
    )
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Journal entry and postings returned"),
            @ApiResponse(responseCode = "401", description = "Missing or invalid Bearer access token", content = @Content),
            @ApiResponse(responseCode = "403", description = "Journal does not involve caller's account", content = @Content),
            @ApiResponse(responseCode = "404", description = "Journal entry not found", content = @Content)
    })
    @GetMapping("/journals/{journalId}")
    public ResponseEntity<WalletTransactionResponse.JournalSummaryResponse> getJournal(
            @Parameter(description = "Journal code (e.g. JE-200010) or numeric journal ID", example = "JE-200010")
            @PathVariable String journalId,
            Authentication authentication
    ) {
        CurrentUser user = CurrentUser.from(authentication, securityProperties);
        return ResponseEntity.ok(ledgerQueryService.getJournal(journalId, user));
    }
}
