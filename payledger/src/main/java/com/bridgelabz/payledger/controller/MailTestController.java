package com.bridgelabz.payledger.controller;

import com.bridgelabz.payledger.service.OtpEmailService;
import com.bridgelabz.payledger.service.OtpEmailService.EmailAsset;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.security.SecureRandom;

/**
 * Public test endpoint for triggering OTP verification emails via {@link OtpEmailService}.
 */
@RestController
@RequestMapping("/api/v1/public/mail")
@Tag(name = "Mail Test", description = "Public test endpoint to trigger and verify OTP email template delivery")
public class MailTestController {

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    private static final int DEFAULT_EXPIRY_SECONDS = 300;

    private final OtpEmailService otpEmailService;

    public MailTestController(OtpEmailService otpEmailService) {
        this.otpEmailService = otpEmailService;
    }

    @Operation(
            summary = "Send a test OTP verification email",
            description = "Triggers OtpEmailService to send the branded HTML + plain-text OTP email to the target address."
    )
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Test OTP email dispatched successfully"),
            @ApiResponse(responseCode = "400", description = "Invalid email or request payload"),
            @ApiResponse(responseCode = "502", description = "SMTP delivery failed"),
            @ApiResponse(responseCode = "503", description = "JavaMailSender is not configured")
    })
    @PostMapping("/test-otp")
    public ResponseEntity<TestOtpEmailResponse> sendTestOtpEmail(@Valid @RequestBody TestOtpEmailRequest request) {
        String recipient = request.toEmail().trim();
        String displayName = (request.userName() != null && !request.userName().isBlank())
                ? request.userName().trim()
                : "Customer";
        String otp = (request.otp() != null && !request.otp().isBlank())
                ? request.otp().trim()
                : String.format("%06d", SECURE_RANDOM.nextInt(1_000_000));
        int expiresInSeconds = (request.expiresInSeconds() != null && request.expiresInSeconds() > 0)
                ? request.expiresInSeconds()
                : DEFAULT_EXPIRY_SECONDS;

        otpEmailService.sendEmailOtp(recipient, displayName, otp, expiresInSeconds);

        return ResponseEntity.ok(new TestOtpEmailResponse(
                "SENT",
                recipient,
                displayName,
                otp,
                expiresInSeconds,
                "Test OTP email sent successfully."
        ));
    }

    @Operation(
            summary = "Serve BridgeLabz logo from database asset store",
            description = "Returns the BridgeLabz logo image stored in payledger.email_asset."
    )
    @ApiResponses({
            @ApiResponse(
                    responseCode = "200",
                    description = "Brand logo image bytes returned",
                    content = @Content(mediaType = "image/png", schema = @Schema(type = "string", format = "binary"))
            )
    })
    @GetMapping("/assets/bridgelabz-logo")
    public ResponseEntity<byte[]> getBrandLogo() {
        EmailAsset logo = otpEmailService.getBrandLogoAsset();
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(logo.contentType()))
                .body(logo.bytes());
    }

    public record TestOtpEmailRequest(
            @NotBlank(message = "toEmail is required")
            @Email(message = "toEmail must be a valid email address")
            @Schema(description = "Recipient email address", example = "anbu@payledger.in")
            String toEmail,

            @Schema(description = "Recipient display name (optional, defaults to Customer)", example = "Anbarasu Annadurai")
            String userName,

            @Schema(description = "6-digit OTP code (optional, auto-generated if omitted)", example = "991502")
            String otp,

            @Schema(description = "OTP expiry in seconds (optional, defaults to 300)", example = "300")
            Integer expiresInSeconds
    ) {
    }

    @Schema(description = "Test OTP email dispatch response")
    public record TestOtpEmailResponse(
            @Schema(description = "Delivery status", example = "SENT")
            String status,
            @Schema(description = "Recipient email address", example = "anbu@payledger.in")
            String toEmail,
            @Schema(description = "Recipient display name", example = "Anbarasu Annadurai")
            String userName,
            @Schema(description = "Dispatched 6-digit OTP code", example = "991502")
            String otp,
            @Schema(description = "OTP expiry duration in seconds", example = "300")
            int expiresInSeconds,
            @Schema(description = "Status message", example = "Test OTP email sent successfully.")
            String message
    ) {
    }
}