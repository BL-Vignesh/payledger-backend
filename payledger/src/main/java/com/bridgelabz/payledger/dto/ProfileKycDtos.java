package com.bridgelabz.payledger.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * Request and response DTOs for Customer Profile, Contact OTP Verification, and KYC workflows.
 */
public final class ProfileKycDtos {

    private ProfileKycDtos() {
    }

    public record UserKycResponse(
            String userId,
            String aadhaarNumber,
            String maskedAadhaar,
            String panNumber,
            String maskedPan,
            String kycStatus,
            String tier,
            String submittedAt,
            String reviewedAt,
            String reviewedByName,
            String reviewerNote
    ) {
    }

    public record SubmitKycRequest(
            @NotBlank(message = "Aadhaar number is required")
            String aadhaarNumber,
            @NotBlank(message = "PAN number is required")
            String panNumber
    ) {
    }

    public record SubmitKycResponse(
            UserKycResponse kyc,
            WalletSummaryResponse summary
    ) {
    }

    public record ContactVerificationResponse(
            boolean mobileVerified,
            boolean emailVerified,
            String mobileVerifiedAt,
            String emailVerifiedAt
    ) {
    }

    public record SendOtpRequest(
            @NotBlank(message = "Verification channel is required")
            String channel
    ) {
    }

    public record SendOtpResponse(
            String channel,
            String maskedTarget,
            int expiresInSeconds,
            String testOtpCode
    ) {
    }

    public record VerifyOtpRequest(
            @NotBlank(message = "Verification channel is required")
            String channel,
            @NotBlank(message = "OTP code is required")
            String otp
    ) {
    }

    public record OpsKycQueueItemResponse(
            String id,
            String userId,
            String customerName,
            String maskedMobile,
            String maskedAadhaar,
            String maskedPan,
            String status,
            String submittedAt,
            String decidedAt,
            String decidedByName,
            String decisionNote
    ) {
    }

    public record DecideKycRequest(
            @NotBlank(message = "Decision is required (APPROVE or REJECT)")
            String decision,
            String decisionNote
    ) {
    }
}
