package com.bridgelabz.payledger.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;

/**
 * Request and response DTOs for Customer Profile, Contact OTP Verification, and KYC workflows.
 */
public final class ProfileKycDtos {

    private ProfileKycDtos() {
    }

    @Schema(description = "Customer KYC status and masked document details")
    public record UserKycResponse(
            @Schema(description = "App user ID", example = "7")
            String userId,
            @Schema(description = "Masked Aadhaar number", example = "XXXX-XXXX-0019")
            String aadhaarNumber,
            @Schema(description = "Masked Aadhaar display string", example = "XXXX-XXXX-0019")
            String maskedAadhaar,
            @Schema(description = "Masked PAN number", example = "AB*****4F")
            String panNumber,
            @Schema(description = "Masked PAN display string", example = "AB*****4F")
            String maskedPan,
            @Schema(description = "Current KYC status", example = "APPROVED")
            String kycStatus,
            @Schema(description = "Current wallet tier", example = "FULL")
            String tier,
            @Schema(description = "Submission timestamp (UTC)", example = "2026-12-09T10:00:00Z")
            String submittedAt,
            @Schema(description = "Review timestamp (UTC)", example = "2026-12-09T10:05:00Z", nullable = true)
            String reviewedAt,
            @Schema(description = "Reviewer display name", example = "KYC Supervisor", nullable = true)
            String reviewedByName,
            @Schema(description = "Reviewer decision note", nullable = true)
            String reviewerNote
    ) {
    }

    @Schema(description = "Aadhaar and PAN KYC submission payload")
    public record SubmitKycRequest(
            @Schema(description = "12-digit Aadhaar number", example = "999999990019")
            @NotBlank(message = "Aadhaar number is required")
            String aadhaarNumber,
            @Schema(description = "10-character Indian PAN", example = "ABCDE1234F")
            @NotBlank(message = "PAN number is required")
            String panNumber
    ) {
    }

    @Schema(description = "KYC submission response containing KYC record and wallet summary")
    public record SubmitKycResponse(
            UserKycResponse kyc,
            WalletSummaryResponse summary
    ) {
    }

    @Schema(description = "Customer mobile and email verification flags and contact change quota")
    public record ContactVerificationResponse(
            @Schema(description = "True when mobile number is verified", example = "false")
            boolean mobileVerified,
            @Schema(description = "True when email address is verified", example = "true")
            boolean emailVerified,
            @Schema(description = "Mobile verification timestamp (UTC)", nullable = true)
            String mobileVerifiedAt,
            @Schema(description = "Email verification timestamp (UTC)", nullable = true)
            String emailVerifiedAt,
            @Schema(description = "Completed mobile number changes", example = "0")
            int mobileChangesUsed,
            @Schema(description = "Remaining mobile number changes allowed", example = "3")
            int mobileChangesRemaining,
            @Schema(description = "Completed email address changes", example = "0")
            int emailChangesUsed,
            @Schema(description = "Remaining email address changes allowed", example = "3")
            int emailChangesRemaining,
            @Schema(description = "Maximum changes allowed per contact channel", example = "3")
            int maxContactChanges
    ) {
        public ContactVerificationResponse(
                boolean mobileVerified,
                boolean emailVerified,
                String mobileVerifiedAt,
                String emailVerifiedAt) {
            this(mobileVerified, emailVerified, mobileVerifiedAt, emailVerifiedAt, 0, 3, 0, 3, 3);
        }
    }

    @Schema(description = "Contact OTP dispatch request")
    public record SendOtpRequest(
            @Schema(description = "Verification channel: MOBILE or EMAIL", example = "EMAIL")
            @NotBlank(message = "Verification channel is required")
            String channel
    ) {
    }

    @Schema(description = "Contact OTP dispatch response")
    public record SendOtpResponse(
            @Schema(description = "Verification channel", example = "EMAIL")
            String channel,
            @Schema(description = "Masked mobile or email target", example = "ra***@payledger.in")
            String maskedTarget,
            @Schema(description = "OTP validity period in seconds", example = "300")
            int expiresInSeconds,
            @Schema(description = "Test OTP code when exposed for local testing", nullable = true)
            String testOtpCode
    ) {
    }

    @Schema(description = "Contact OTP verification request")
    public record VerifyOtpRequest(
            @Schema(description = "Verification channel: MOBILE or EMAIL", example = "EMAIL")
            @NotBlank(message = "Verification channel is required")
            String channel,
            @Schema(description = "6-digit OTP code", example = "123456")
            @NotBlank(message = "OTP code is required")
            String otp
    ) {
    }

    @Schema(description = "Contact change OTP dispatch request")
    public record SendContactChangeOtpRequest(
            @Schema(description = "Verification channel: MOBILE or EMAIL", example = "EMAIL")
            @NotBlank(message = "Verification channel is required")
            String channel,
            @Schema(description = "New mobile number (10 digits) or email address", example = "newuser@payledger.in")
            @NotBlank(message = "New contact value is required")
            String newValue
    ) {
    }

    @Schema(description = "Contact change OTP verification request")
    public record VerifyContactChangeOtpRequest(
            @Schema(description = "Verification channel: MOBILE or EMAIL", example = "EMAIL")
            @NotBlank(message = "Verification channel is required")
            String channel,
            @Schema(description = "New mobile number (10 digits) or email address", example = "newuser@payledger.in")
            @NotBlank(message = "New contact value is required")
            String newValue,
            @Schema(description = "6-digit OTP code", example = "123456")
            @NotBlank(message = "OTP code is required")
            String otp
    ) {
    }

    @Schema(description = "Operations KYC review queue item")
    public record OpsKycQueueItemResponse(
            @Schema(description = "KYC submission ID", example = "1")
            String id,
            @Schema(description = "Customer user ID", example = "7")
            String userId,
            @Schema(description = "Customer full name", example = "Ravi Kumar")
            String customerName,
            @Schema(description = "Masked customer mobile", example = "98•••••210")
            String maskedMobile,
            @Schema(description = "Masked Aadhaar number", example = "XXXX-XXXX-0019")
            String maskedAadhaar,
            @Schema(description = "Masked PAN number", example = "AB*****4F")
            String maskedPan,
            @Schema(description = "Review status label (Pending, Approved, Rejected)", example = "Pending")
            String status,
            @Schema(description = "Submission timestamp (UTC)", example = "2026-12-09T10:00:00Z")
            String submittedAt,
            @Schema(description = "Decision timestamp (UTC)", nullable = true)
            String decidedAt,
            @Schema(description = "Staff reviewer name", nullable = true)
            String decidedByName,
            @Schema(description = "Reviewer note or reason", nullable = true)
            String decisionNote
    ) {
    }

    @Schema(description = "Operations KYC approval/rejection decision payload")
    public record DecideKycRequest(
            @Schema(description = "Decision action: APPROVE or REJECT", example = "APPROVE")
            @NotBlank(message = "Decision is required (APPROVE or REJECT)")
            String decision,
            @Schema(description = "Optional reviewer note", example = "Verified Aadhaar and PAN details")
            String decisionNote
    ) {
    }
}
