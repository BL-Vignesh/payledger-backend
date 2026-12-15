package com.bridgelabz.payledger.controller;

import com.bridgelabz.payledger.dto.ProfileKycDtos.ContactVerificationResponse;
import com.bridgelabz.payledger.dto.ProfileKycDtos.SendContactChangeOtpRequest;
import com.bridgelabz.payledger.dto.ProfileKycDtos.SendOtpRequest;
import com.bridgelabz.payledger.dto.ProfileKycDtos.SendOtpResponse;
import com.bridgelabz.payledger.dto.ProfileKycDtos.SubmitKycRequest;
import com.bridgelabz.payledger.dto.ProfileKycDtos.SubmitKycResponse;
import com.bridgelabz.payledger.dto.ProfileKycDtos.UserKycResponse;
import com.bridgelabz.payledger.dto.ProfileKycDtos.VerifyContactChangeOtpRequest;
import com.bridgelabz.payledger.dto.ProfileKycDtos.VerifyOtpRequest;
import com.bridgelabz.payledger.security.CurrentUser;
import com.bridgelabz.payledger.security.KeycloakSecurityProperties;
import com.bridgelabz.payledger.service.ProfileKycService;
import io.swagger.v3.oas.annotations.Operation;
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

    @Operation(
            summary = "Get customer KYC status",
            description = "Returns the authenticated customer's masked Aadhaar/PAN submission details, KYC review status, and current tier."
    )
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Customer KYC details returned"),
            @ApiResponse(responseCode = "401", description = "Missing or invalid Bearer access token", content = @Content),
            @ApiResponse(responseCode = "403", description = "Caller lacks CUSTOMER or MERCHANT role in customer realm", content = @Content)
    })
    @GetMapping("/kyc")
    public ResponseEntity<UserKycResponse> getKyc(Authentication authentication) {
        return ResponseEntity.ok(profileKycService.getUserKyc(CurrentUser.from(authentication, securityProperties)));
    }

    @Operation(
            summary = "Submit Aadhaar & PAN for KYC verification",
            description = "Validates Aadhaar (Verhoeff checksum) and PAN formats, verifies duplicate document uniqueness, and submits for Operations review."
    )
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "KYC submitted and updated summary returned"),
            @ApiResponse(responseCode = "400", description = "Invalid Aadhaar/PAN, unverified email, or duplicate document", content = @Content),
            @ApiResponse(responseCode = "401", description = "Missing or invalid Bearer access token", content = @Content),
            @ApiResponse(responseCode = "403", description = "Caller lacks CUSTOMER or MERCHANT role in customer realm", content = @Content)
    })
    @PostMapping("/kyc")
    public ResponseEntity<SubmitKycResponse> submitKyc(
            @Valid @RequestBody SubmitKycRequest request,
            Authentication authentication) {
        return ResponseEntity.ok(
                profileKycService.submitKyc(CurrentUser.from(authentication, securityProperties), request));
    }

    @Operation(
            summary = "Get mobile and email verification status",
            description = "Returns verification flags and timestamps for the authenticated user's mobile number and email address."
    )
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Contact verification status returned"),
            @ApiResponse(responseCode = "401", description = "Missing or invalid Bearer access token", content = @Content),
            @ApiResponse(responseCode = "403", description = "Caller lacks CUSTOMER or MERCHANT role in customer realm", content = @Content)
    })
    @GetMapping("/verification")
    public ResponseEntity<ContactVerificationResponse> getVerification(Authentication authentication) {
        return ResponseEntity.ok(
                profileKycService.getContactVerification(CurrentUser.from(authentication, securityProperties)));
    }

    @Operation(
            summary = "Send 6-digit OTP to mobile or email",
            description = "Dispatches a 6-digit verification OTP to the customer's registered MOBILE or EMAIL channel."
    )
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Verification OTP dispatched"),
            @ApiResponse(responseCode = "400", description = "Unsupported channel or missing registered contact", content = @Content),
            @ApiResponse(responseCode = "401", description = "Missing or invalid Bearer access token", content = @Content),
            @ApiResponse(responseCode = "403", description = "Caller lacks CUSTOMER or MERCHANT role in customer realm", content = @Content),
            @ApiResponse(responseCode = "502", description = "SMTP email delivery failed", content = @Content),
            @ApiResponse(responseCode = "503", description = "Email service is not configured", content = @Content)
    })
    @PostMapping("/verification/send-otp")
    public ResponseEntity<SendOtpResponse> sendOtp(
            @Valid @RequestBody SendOtpRequest request,
            Authentication authentication) {
        return ResponseEntity.ok(
                profileKycService.sendContactOtp(CurrentUser.from(authentication, securityProperties), request));
    }

    @Operation(
            summary = "Verify 6-digit mobile or email OTP",
            description = "Verifies an active 6-digit OTP for MOBILE or EMAIL and marks the corresponding contact channel as verified."
    )
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Contact OTP verified and updated verification status returned"),
            @ApiResponse(responseCode = "400", description = "Invalid or expired OTP code", content = @Content),
            @ApiResponse(responseCode = "401", description = "Missing or invalid Bearer access token", content = @Content),
            @ApiResponse(responseCode = "403", description = "Caller lacks CUSTOMER or MERCHANT role in customer realm", content = @Content)
    })
    @PostMapping("/verification/verify-otp")
    public ResponseEntity<ContactVerificationResponse> verifyOtp(
            @Valid @RequestBody VerifyOtpRequest request,
            Authentication authentication) {
        return ResponseEntity.ok(
                profileKycService.verifyContactOtp(CurrentUser.from(authentication, securityProperties), request));
    }

    @Operation(
            summary = "Send 6-digit OTP to a new mobile number or email address",
            description = "Validates the new contact value, enforces the 3-change limit per channel, checks uniqueness, and sends an OTP to the new target."
    )
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Contact change OTP dispatched to new target"),
            @ApiResponse(responseCode = "400", description = "Invalid channel/value, same as current contact, or 3-change limit reached", content = @Content),
            @ApiResponse(responseCode = "401", description = "Missing or invalid Bearer access token", content = @Content),
            @ApiResponse(responseCode = "403", description = "Caller lacks CUSTOMER or MERCHANT role in customer realm", content = @Content),
            @ApiResponse(responseCode = "409", description = "Mobile number or email already linked to another account", content = @Content)
    })
    @PostMapping("/verification/change/send-otp")
    public ResponseEntity<SendOtpResponse> sendContactChangeOtp(
            @Valid @RequestBody SendContactChangeOtpRequest request,
            Authentication authentication) {
        return ResponseEntity.ok(
                profileKycService.sendContactChangeOtp(CurrentUser.from(authentication, securityProperties), request));
    }

    @Operation(
            summary = "Verify 6-digit OTP and update mobile number or email address",
            description = "Verifies the OTP sent to the new contact, updates the profile contact, marks it verified, syncs email to Keycloak, and increments the change count."
    )
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Contact updated, verified, and updated verification status returned"),
            @ApiResponse(responseCode = "400", description = "Invalid/expired OTP, invalid value, or 3-change limit reached", content = @Content),
            @ApiResponse(responseCode = "401", description = "Missing or invalid Bearer access token", content = @Content),
            @ApiResponse(responseCode = "403", description = "Caller lacks CUSTOMER or MERCHANT role in customer realm", content = @Content),
            @ApiResponse(responseCode = "409", description = "Mobile number or email already linked to another account", content = @Content)
    })
    @PostMapping("/verification/change/verify-otp")
    public ResponseEntity<ContactVerificationResponse> verifyContactChangeOtp(
            @Valid @RequestBody VerifyContactChangeOtpRequest request,
            Authentication authentication) {
        return ResponseEntity.ok(
                profileKycService.verifyContactChangeOtp(CurrentUser.from(authentication, securityProperties), request));
    }
}
