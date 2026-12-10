package com.bridgelabz.payledger.service;

import com.bridgelabz.payledger.dto.ProfileKycDtos.ContactVerificationResponse;
import com.bridgelabz.payledger.dto.ProfileKycDtos.DecideKycRequest;
import com.bridgelabz.payledger.dto.ProfileKycDtos.OpsKycQueueItemResponse;
import com.bridgelabz.payledger.dto.ProfileKycDtos.SendOtpRequest;
import com.bridgelabz.payledger.dto.ProfileKycDtos.SendOtpResponse;
import com.bridgelabz.payledger.dto.ProfileKycDtos.SubmitKycRequest;
import com.bridgelabz.payledger.dto.ProfileKycDtos.SubmitKycResponse;
import com.bridgelabz.payledger.dto.ProfileKycDtos.UserKycResponse;
import com.bridgelabz.payledger.dto.ProfileKycDtos.VerifyOtpRequest;
import com.bridgelabz.payledger.dto.WalletSummaryResponse;
import com.bridgelabz.payledger.entity.AppUser;
import com.bridgelabz.payledger.repository.ProfileKycRepository;
import com.bridgelabz.payledger.repository.ProfileKycRepository.KycSubmissionRow;
import com.bridgelabz.payledger.repository.ProfileKycRepository.OtpChallengeRow;
import com.bridgelabz.payledger.security.CurrentUser;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

@Service
public class ProfileKycService {

    private static final Pattern AADHAAR_PATTERN = Pattern.compile("^[2-9](?:\\d{11}|\\d{15})$");
    private static final Pattern PAN_PATTERN = Pattern.compile("^[A-Z]{5}[0-9]{4}[A-Z]$");
    private static final Pattern OTP_PATTERN = Pattern.compile("^\\d{6}$");
    private static final int OTP_EXPIRY_SECONDS = 300;
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private final WalletAccountService walletAccountService;
    private final WalletLedgerService walletLedgerService;
    private final ProfileKycRepository profileKycRepository;

    public ProfileKycService(
            WalletAccountService walletAccountService,
            WalletLedgerService walletLedgerService,
            ProfileKycRepository profileKycRepository) {
        this.walletAccountService = walletAccountService;
        this.walletLedgerService = walletLedgerService;
        this.profileKycRepository = profileKycRepository;
    }

    @Transactional(readOnly = true)
    public UserKycResponse getUserKyc(CurrentUser currentUser) {
        AppUser user = walletAccountService.resolveAppUser(currentUser);
        Optional<KycSubmissionRow> latest = profileKycRepository.findLatestKycByUserId(user.getId());
        return toUserKycResponse(user, latest.orElse(null));
    }

    @Transactional
    public SubmitKycResponse submitKyc(CurrentUser currentUser, SubmitKycRequest request) {
        String cleanDigits = request.aadhaarNumber().replaceAll("\\D", "");
        String cleanPan = request.panNumber().trim().toUpperCase(Locale.ROOT);

        if (!AADHAAR_PATTERN.matcher(cleanDigits).matches()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Enter a valid 12-digit Aadhaar number or 16-digit VID (cannot start with 0 or 1).");
        }
        if (!PAN_PATTERN.matcher(cleanPan).matches()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Enter a valid 10-character PAN number (example: ABCDE1234F).");
        }

        AppUser user = walletAccountService.resolveAppUser(currentUser);
        if ("APPROVED".equalsIgnoreCase(user.getKycStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Full KYC is already approved.");
        }

        String maskedAadhaar = maskAadhaar(cleanDigits);
        String maskedPan = maskPan(cleanPan);
        profileKycRepository.upsertKycSubmission(
                user.getId(),
                maskedAadhaar,
                sha256Hex(cleanDigits),
                maskedPan,
                sha256Hex(cleanPan)
        );
        profileKycRepository.updateUserKycStatusAndTier(user.getId(), "SUBMITTED", null);

        user.setKycStatus("SUBMITTED");
        KycSubmissionRow latest = profileKycRepository.findLatestKycByUserId(user.getId()).orElse(null);
        WalletSummaryResponse summary = walletLedgerService.getWalletSummary(currentUser);
        return new SubmitKycResponse(toUserKycResponse(user, latest), summary);
    }

    @Transactional(readOnly = true)
    public ContactVerificationResponse getContactVerification(CurrentUser currentUser) {
        AppUser user = walletAccountService.resolveAppUser(currentUser);
        return profileKycRepository.findContactVerification(user.getId());
    }

    @Transactional
    public SendOtpResponse sendContactOtp(CurrentUser currentUser, SendOtpRequest request) {
        String channel = normalizeChannel(request.channel());
        AppUser user = walletAccountService.resolveAppUser(currentUser);

        String target;
        String maskedTarget;
        if ("MOBILE".equals(channel)) {
            if (user.getMobile() == null || user.getMobile().isBlank()) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "No mobile number on profile.");
            }
            target = user.getMobile();
            maskedTarget = maskMobile(target);
        } else {
            if (user.getEmail() == null || user.getEmail().isBlank()) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "No email address on profile.");
            }
            target = user.getEmail();
            maskedTarget = maskEmail(target);
        }

        String otp = String.format("%06d", SECURE_RANDOM.nextInt(1_000_000));
        Instant expiresAt = Instant.now().plusSeconds(OTP_EXPIRY_SECONDS);
        profileKycRepository.createContactOtpChallenge(user.getId(), channel, target, sha256Hex(otp), expiresAt);

        return new SendOtpResponse(channel, maskedTarget, OTP_EXPIRY_SECONDS, otp);
    }

    @Transactional
    public ContactVerificationResponse verifyContactOtp(CurrentUser currentUser, VerifyOtpRequest request) {
        String channel = normalizeChannel(request.channel());
        String cleanOtp = request.otp().replaceAll("\\D", "");
        if (!OTP_PATTERN.matcher(cleanOtp).matches()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Enter the 6-digit OTP code.");
        }

        AppUser user = walletAccountService.resolveAppUser(currentUser);
        OtpChallengeRow challenge = profileKycRepository.findLatestActiveOtp(user.getId(), channel)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "No active OTP found. Please request a new OTP."));

        if (Instant.now().isAfter(challenge.expiresAt())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "OTP has expired. Please request a new OTP.");
        }
        if (!MessageDigest.isEqual(
                challenge.otpHash().getBytes(StandardCharsets.UTF_8),
                sha256Hex(cleanOtp).getBytes(StandardCharsets.UTF_8))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid OTP code.");
        }

        profileKycRepository.markOtpConsumed(challenge.id());
        profileKycRepository.markContactVerified(user.getId(), channel);
        return profileKycRepository.findContactVerification(user.getId());
    }

    @Transactional(readOnly = true)
    public List<OpsKycQueueItemResponse> getOpsKycQueue() {
        return profileKycRepository.findOpsKycQueue();
    }

    @Transactional
    public void decideOpsKyc(long submissionId, CurrentUser staffUser, DecideKycRequest request) {
        String decision = request.decision().trim().toUpperCase(Locale.ROOT);
        String targetStatus;
        String tierCode;
        if ("APPROVE".equals(decision) || "APPROVED".equals(decision)) {
            targetStatus = "APPROVED";
            tierCode = "FULL";
        } else if ("REJECT".equals(decision) || "REJECTED".equals(decision)) {
            targetStatus = "REJECTED";
            tierCode = null;
        } else {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Decision must be APPROVE or REJECT.");
        }

        String staffName = (staffUser.username() != null && !staffUser.username().isBlank())
                ? staffUser.username()
                : "Operations Supervisor";

        Long userId = profileKycRepository.decideKycSubmission(
                        submissionId, targetStatus, staffName, request.decisionNote())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "KYC submission not found."));

        profileKycRepository.updateUserKycStatusAndTier(userId, targetStatus, tierCode);
    }

    private UserKycResponse toUserKycResponse(AppUser user, KycSubmissionRow row) {
        String maskedAadhaar = row != null && row.maskedAadhaar() != null ? row.maskedAadhaar() : "";
        String maskedPan = row != null && row.maskedPan() != null ? row.maskedPan() : "";
        return new UserKycResponse(
                String.valueOf(user.getId()),
                maskedAadhaar,
                maskedAadhaar,
                maskedPan,
                maskedPan,
                user.getKycStatus(),
                user.getTierCode(),
                row != null ? row.submittedAt() : null,
                row != null ? row.decidedAt() : null,
                row != null ? row.decidedByName() : null,
                row != null ? row.decisionReason() : null
        );
    }

    private String normalizeChannel(String rawChannel) {
        String upper = rawChannel == null ? "" : rawChannel.trim().toUpperCase(Locale.ROOT);
        if (!"MOBILE".equals(upper) && !"EMAIL".equals(upper)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Channel must be MOBILE or EMAIL.");
        }
        return upper;
    }

    private String maskAadhaar(String digits) {
        String last4 = digits.substring(digits.length() - 4);
        return digits.length() == 16
                ? "XXXX-XXXX-XXXX-" + last4
                : "XXXX-XXXX-" + last4;
    }

    private String maskPan(String pan) {
        return pan.substring(0, 2) + "*****" + pan.substring(pan.length() - 3);
    }

    private String maskMobile(String mobile) {
        return mobile.length() >= 5
                ? mobile.substring(0, 2) + "•••••" + mobile.substring(mobile.length() - 3)
                : mobile;
    }

    private String maskEmail(String email) {
        int at = email.indexOf('@');
        if (at <= 1) {
            return email;
        }
        return email.charAt(0) + "***" + email.substring(at);
    }

    private String sha256Hex(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (Exception ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }
}
