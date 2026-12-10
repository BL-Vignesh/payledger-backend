package com.bridgelabz.payledger.controller;

import com.bridgelabz.payledger.dto.ProfileKycDtos.ContactVerificationResponse;
import com.bridgelabz.payledger.dto.ProfileKycDtos.SendOtpRequest;
import com.bridgelabz.payledger.dto.ProfileKycDtos.SendOtpResponse;
import com.bridgelabz.payledger.dto.ProfileKycDtos.SubmitKycRequest;
import com.bridgelabz.payledger.dto.ProfileKycDtos.SubmitKycResponse;
import com.bridgelabz.payledger.dto.ProfileKycDtos.UserKycResponse;
import com.bridgelabz.payledger.dto.ProfileKycDtos.VerifyOtpRequest;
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
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Customer Profile, Mobile/Email OTP verification, and Aadhaar/PAN KYC submission endpoints.
 */
@RestController
@RequestMapping("/api/v1/wallet")
@Tag(name = "Profile & KYC", description = "Customer KYC submission and mobile/email OTP verification")
@SecurityRequirement(name = "bearerAuth")
public class ProfileKycController {

    private final ProfileKycService profileKycService;
    private final KeycloakSecurityProperties securityProperties;

    public ProfileKycController(
            ProfileKycService profileKycService,
            KeycloakSecurityProperties securityProperties) {
        this.profileKycService = profileKycService;
        this.securityProperties = securityProperties;
    }

    @Operation(summary = "Get customer KYC status")
    @GetMapping("/kyc")
    public ResponseEntity<UserKycResponse> getKyc(Authentication authentication) {
        return ResponseEntity.ok(profileKycService.getUserKyc(CurrentUser.from(authentication, securityProperties)));
    }

    @Operation(summary = "Submit Aadhaar & PAN for KYC verification")
    @PostMapping("/kyc")
    public ResponseEntity<SubmitKycResponse> submitKyc(
            @Valid @RequestBody SubmitKycRequest request,
            Authentication authentication) {
        return ResponseEntity.ok(
                profileKycService.submitKyc(CurrentUser.from(authentication, securityProperties), request));
    }

    @Operation(summary = "Get mobile and email verification status")
    @GetMapping("/verification")
    public ResponseEntity<ContactVerificationResponse> getVerification(Authentication authentication) {
        return ResponseEntity.ok(
                profileKycService.getContactVerification(CurrentUser.from(authentication, securityProperties)));
    }

    @Operation(summary = "Send 6-digit OTP to mobile or email")
    @PostMapping("/verification/send-otp")
    public ResponseEntity<SendOtpResponse> sendOtp(
            @Valid @RequestBody SendOtpRequest request,
            Authentication authentication) {
        return ResponseEntity.ok(
                profileKycService.sendContactOtp(CurrentUser.from(authentication, securityProperties), request));
    }

    @Operation(summary = "Verify 6-digit mobile or email OTP")
    @PostMapping("/verification/verify-otp")
    public ResponseEntity<ContactVerificationResponse> verifyOtp(
            @Valid @RequestBody VerifyOtpRequest request,
            Authentication authentication) {
        return ResponseEntity.ok(
                profileKycService.verifyContactOtp(CurrentUser.from(authentication, securityProperties), request));
    }
}
