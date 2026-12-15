package com.bridgelabz.payledger.controller;

import com.bridgelabz.payledger.dto.ChangePinRequest;
import com.bridgelabz.payledger.dto.ForgotPinRequest;
import com.bridgelabz.payledger.dto.PinMailOtpRequest;
import com.bridgelabz.payledger.dto.PinOtpVerificationResponse;
import com.bridgelabz.payledger.dto.PinStatusResponse;
import com.bridgelabz.payledger.dto.SendPinOtpResponse;
import com.bridgelabz.payledger.dto.SetPinRequest;
import com.bridgelabz.payledger.dto.VerifyPinOtpRequest;
import com.bridgelabz.payledger.dto.WalletSummaryResponse;
import com.bridgelabz.payledger.security.CurrentUser;
import com.bridgelabz.payledger.security.KeycloakSecurityProperties;
import com.bridgelabz.payledger.service.AppPinService;
import io.swagger.v3.oas.annotations.Operation;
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
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Customer Wallet App PIN status, initial setup, and email-OTP-validated Change/Forgot PIN endpoints.
 */
@RestController
@RequestMapping("/api/v1/wallet/pin")
@Tag(
        name = "Wallet PIN",
        description = "Wallet App PIN status, initial setup, and email-validated Change PIN & Forgot PIN workflows"
)
@SecurityRequirement(name = "bearerAuth")
public class WalletPinController {

    private final AppPinService appPinService;
    private final KeycloakSecurityProperties securityProperties;

    public WalletPinController(
            AppPinService appPinService,
            KeycloakSecurityProperties securityProperties
    ) {
        this.appPinService = appPinService;
        this.securityProperties = securityProperties;
    }

    @Operation(
            summary = "Get wallet App PIN status",
            description = "Returns whether the authenticated customer has configured an App PIN."
    )
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "App PIN status returned"),
            @ApiResponse(responseCode = "401", description = "Missing or invalid Bearer access token", content = @Content),
            @ApiResponse(responseCode = "403", description = "Caller lacks CUSTOMER or MERCHANT role in customer realm", content = @Content)
    })
    @GetMapping
    public ResponseEntity<PinStatusResponse> getPinStatus(Authentication authentication) {
        CurrentUser user = CurrentUser.from(authentication, securityProperties);
        return ResponseEntity.ok(appPinService.getPinStatus(user));
    }

    @Operation(
            summary = "Set wallet App PIN",
            description = "Configures the authenticated user's initial 4-6 digit transfer confirmation PIN using BCrypt. Fails if an App PIN is already configured; use Change PIN or Forgot PIN with email validation instead."
    )
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Initial App PIN configured and wallet summary returned"),
            @ApiResponse(responseCode = "400", description = "Invalid PIN format or App PIN is already set", content = @Content),
            @ApiResponse(responseCode = "401", description = "Missing or invalid Bearer access token", content = @Content),
            @ApiResponse(responseCode = "403", description = "Caller lacks CUSTOMER or MERCHANT role in customer realm", content = @Content)
    })
    @PostMapping
    public ResponseEntity<WalletSummaryResponse> setPin(
            @Valid @RequestBody SetPinRequest request,
            Authentication authentication
    ) {
        CurrentUser user = CurrentUser.from(authentication, securityProperties);
        return ResponseEntity.ok(appPinService.setWalletPin(user, request));
    }

    @Operation(
            summary = "Send email OTP for Change PIN",
            description = "Validates that the user has an existing App PIN and a valid registered email (matching the supplied email if provided), then sends a 6-digit OTP email for Change PIN.",
            requestBody = @io.swagger.v3.oas.annotations.parameters.RequestBody(
                    required = false,
                    content = @Content(schema = @Schema(implementation = PinMailOtpRequest.class))
            )
    )
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Change PIN OTP email sent"),
            @ApiResponse(responseCode = "400", description = "PIN not configured yet, missing/invalid profile email, or email mismatch", content = @Content),
            @ApiResponse(responseCode = "401", description = "Missing or invalid Bearer access token", content = @Content),
            @ApiResponse(responseCode = "403", description = "Caller lacks CUSTOMER or MERCHANT role in customer realm", content = @Content),
            @ApiResponse(responseCode = "502", description = "SMTP delivery failed", content = @Content),
            @ApiResponse(responseCode = "503", description = "Email service is not configured", content = @Content)
    })
    @PostMapping("/change/send-otp")
    public ResponseEntity<SendPinOtpResponse> sendChangePinOtp(
            @Valid @RequestBody(required = false) PinMailOtpRequest request,
            Authentication authentication
    ) {
        CurrentUser user = CurrentUser.from(authentication, securityProperties);
        return ResponseEntity.ok(appPinService.sendChangePinEmailOtp(user, request));
    }

    @Operation(
            summary = "Change wallet App PIN (email validation required)",
            description = "Validates the user's current App PIN, registered email, and active 6-digit email OTP before updating the PIN with BCrypt."
    )
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "App PIN changed and wallet summary returned"),
            @ApiResponse(responseCode = "400", description = "Incorrect current PIN, invalid/expired email OTP, email mismatch, or invalid PIN format", content = @Content),
            @ApiResponse(responseCode = "401", description = "Missing or invalid Bearer access token", content = @Content),
            @ApiResponse(responseCode = "403", description = "Caller lacks CUSTOMER or MERCHANT role in customer realm", content = @Content)
    })
    @PostMapping("/change")
    public ResponseEntity<WalletSummaryResponse> changePin(
            @Valid @RequestBody ChangePinRequest request,
            Authentication authentication
    ) {
        CurrentUser user = CurrentUser.from(authentication, securityProperties);
        return ResponseEntity.ok(appPinService.changeWalletPin(user, request));
    }

    @Operation(
            summary = "Send email OTP for Forgot PIN",
            description = "Validates the user's registered email (matching the supplied email if provided) and sends a 6-digit OTP email for Forgot PIN recovery.",
            requestBody = @io.swagger.v3.oas.annotations.parameters.RequestBody(
                    required = false,
                    content = @Content(schema = @Schema(implementation = PinMailOtpRequest.class))
            )
    )
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Forgot PIN OTP email sent"),
            @ApiResponse(responseCode = "400", description = "Missing/invalid profile email or email mismatch", content = @Content),
            @ApiResponse(responseCode = "401", description = "Missing or invalid Bearer access token", content = @Content),
            @ApiResponse(responseCode = "403", description = "Caller lacks CUSTOMER or MERCHANT role in customer realm", content = @Content),
            @ApiResponse(responseCode = "502", description = "SMTP delivery failed", content = @Content),
            @ApiResponse(responseCode = "503", description = "Email service is not configured", content = @Content)
    })
    @PostMapping("/forgot/send-otp")
    public ResponseEntity<SendPinOtpResponse> sendForgotPinOtp(
            @Valid @RequestBody(required = false) PinMailOtpRequest request,
            Authentication authentication
    ) {
        CurrentUser user = CurrentUser.from(authentication, securityProperties);
        return ResponseEntity.ok(appPinService.sendForgotPinEmailOtp(user, request));
    }

    @Operation(
            summary = "Reset forgotten wallet App PIN (email validation required)",
            description = "Validates the user's registered email and active 6-digit Forgot PIN email OTP, then resets the App PIN with BCrypt."
    )
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "App PIN reset and wallet summary returned"),
            @ApiResponse(responseCode = "400", description = "Invalid/expired email OTP, email mismatch, or invalid PIN format", content = @Content),
            @ApiResponse(responseCode = "401", description = "Missing or invalid Bearer access token", content = @Content),
            @ApiResponse(responseCode = "403", description = "Caller lacks CUSTOMER or MERCHANT role in customer realm", content = @Content)
    })
    @PostMapping("/forgot")
    public ResponseEntity<WalletSummaryResponse> forgotPin(
            @Valid @RequestBody ForgotPinRequest request,
            Authentication authentication
    ) {
        CurrentUser user = CurrentUser.from(authentication, securityProperties);
        return ResponseEntity.ok(appPinService.resetForgottenPin(user, request));
    }

    @Operation(
            summary = "Verify PIN email OTP",
            description = "Pre-validates the 6-digit email OTP for CHANGE_PIN or FORGOT_PIN before submitting the new PIN."
    )
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Email OTP verified"),
            @ApiResponse(responseCode = "400", description = "Invalid purpose, invalid/expired OTP, or email mismatch", content = @Content),
            @ApiResponse(responseCode = "401", description = "Missing or invalid Bearer access token", content = @Content),
            @ApiResponse(responseCode = "403", description = "Caller lacks CUSTOMER or MERCHANT role in customer realm", content = @Content)
    })
    @PostMapping("/verify-otp")
    public ResponseEntity<PinOtpVerificationResponse> verifyPinOtp(
            @Valid @RequestBody VerifyPinOtpRequest request,
            Authentication authentication
    ) {
        CurrentUser user = CurrentUser.from(authentication, securityProperties);
        return ResponseEntity.ok(appPinService.verifyPinEmailOtp(user, request));
    }
}
