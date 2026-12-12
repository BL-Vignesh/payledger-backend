package com.bridgelabz.payledger.controller;

import com.bridgelabz.payledger.dto.ProfileKycDtos.DecideKycRequest;
import com.bridgelabz.payledger.dto.ProfileKycDtos.OpsKycQueueItemResponse;
import com.bridgelabz.payledger.security.CurrentUser;
import com.bridgelabz.payledger.security.KeycloakSecurityProperties;
import com.bridgelabz.payledger.service.ProfileKycService;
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
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Operations staff KYC review queue and approval endpoints.
 */
@RestController
@RequestMapping("/api/v1/ops/kyc")
@Tag(name = "Operations KYC", description = "Operations queue and decision endpoints for customer KYC")
@SecurityRequirement(name = "bearerAuth")
public class OpsKycController {

    private final ProfileKycService profileKycService;
    private final KeycloakSecurityProperties securityProperties;

    public OpsKycController(
            ProfileKycService profileKycService,
            KeycloakSecurityProperties securityProperties) {
        this.profileKycService = profileKycService;
        this.securityProperties = securityProperties;
    }

    @Operation(
            summary = "List customer KYC submissions",
            description = "Returns the staff Operations KYC review queue ordered by submission timestamp descending."
    )
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "KYC review queue returned"),
            @ApiResponse(responseCode = "401", description = "Missing or invalid Bearer access token", content = @Content),
            @ApiResponse(responseCode = "403", description = "Caller lacks authorized staff role in staff realm", content = @Content)
    })
    @GetMapping
    public ResponseEntity<List<OpsKycQueueItemResponse>> listQueue() {
        return ResponseEntity.ok(profileKycService.getOpsKycQueue());
    }

    @Operation(
            summary = "Approve or reject a customer KYC submission",
            description = "Records a maker-checked Operations decision (APPROVE or REJECT) on a customer KYC submission and upgrades approved customers to FULL tier."
    )
    @ApiResponses({
            @ApiResponse(responseCode = "204", description = "KYC decision recorded"),
            @ApiResponse(responseCode = "400", description = "Invalid decision value", content = @Content),
            @ApiResponse(responseCode = "401", description = "Missing or invalid Bearer access token", content = @Content),
            @ApiResponse(responseCode = "403", description = "Caller lacks authorized staff role in staff realm", content = @Content),
            @ApiResponse(responseCode = "404", description = "KYC submission not found", content = @Content)
    })
    @PostMapping("/{submissionId}/decide")
    public ResponseEntity<Void> decide(
            @Parameter(description = "Numeric KYC submission ID", example = "1")
            @PathVariable long submissionId,
            @Valid @RequestBody DecideKycRequest request,
            Authentication authentication) {
        profileKycService.decideOpsKyc(
                submissionId,
                CurrentUser.from(authentication, securityProperties),
                request);
        return ResponseEntity.noContent().build();
    }
}
