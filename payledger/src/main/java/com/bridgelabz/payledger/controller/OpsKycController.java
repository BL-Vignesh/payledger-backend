package com.bridgelabz.payledger.controller;

import com.bridgelabz.payledger.dto.ProfileKycDtos.DecideKycRequest;
import com.bridgelabz.payledger.dto.ProfileKycDtos.OpsKycQueueItemResponse;
import com.bridgelabz.payledger.security.CurrentUser;
import com.bridgelabz.payledger.security.KeycloakSecurityProperties;
import com.bridgelabz.payledger.service.ProfileKycService;
import io.swagger.v3.oas.annotations.Operation;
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

    @Operation(summary = "List customer KYC submissions")
    @GetMapping
    public ResponseEntity<List<OpsKycQueueItemResponse>> listQueue() {
        return ResponseEntity.ok(profileKycService.getOpsKycQueue());
    }

    @Operation(summary = "Approve or reject a customer KYC submission")
    @PostMapping("/{submissionId}/decide")
    public ResponseEntity<Void> decide(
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
