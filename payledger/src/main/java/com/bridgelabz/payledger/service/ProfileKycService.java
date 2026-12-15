package com.bridgelabz.payledger.service;

import com.bridgelabz.payledger.dto.ProfileKycDtos.ContactVerificationResponse;
import com.bridgelabz.payledger.dto.ProfileKycDtos.DecideKycRequest;
import com.bridgelabz.payledger.dto.ProfileKycDtos.OpsKycQueueItemResponse;
import com.bridgelabz.payledger.dto.ProfileKycDtos.SendContactChangeOtpRequest;
import com.bridgelabz.payledger.dto.ProfileKycDtos.SendOtpRequest;
import com.bridgelabz.payledger.dto.ProfileKycDtos.SendOtpResponse;
import com.bridgelabz.payledger.dto.ProfileKycDtos.SubmitKycRequest;
import com.bridgelabz.payledger.dto.ProfileKycDtos.SubmitKycResponse;
import com.bridgelabz.payledger.dto.ProfileKycDtos.UserKycResponse;
import com.bridgelabz.payledger.dto.ProfileKycDtos.VerifyContactChangeOtpRequest;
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

    private static final Pattern AADHAAR_PATTERN = Pattern.compile("^[2-9]\\d{11}$");
    private static final Pattern PAN_PATTERN = Pattern.compile("^[A-Z]{5}[0-9]{4}[A-Z]$");
    private static final Pattern MOBILE_PATTERN = Pattern.compile("^[6-9]\\d{9}$");
    private static final Pattern EMAIL_PATTERN = Pattern.compile("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$");
    private static final Pattern OTP_PATTERN = Pattern.compile("^\\d{6}$");
    private static final int OTP_EXPIRY_SECONDS = 300;
    private static final int MAX_CONTACT_CHANGES = 3;
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    private static final String AUTO_MAKER_NOTE =
            "Auto-verified format, Verhoeff checksum, and uniqueness; awaiting Checker approval";

    private static final int[][] VERHOEFF_D = {
            {0, 1, 2, 3, 4, 5, 6, 7, 8, 9},
            {1, 2, 3, 4, 0, 6, 7, 8, 9, 5},
            {2, 3, 4, 0, 1, 7, 8, 9, 5, 6},
            {3, 4, 0, 1, 2, 8, 9, 5, 6, 7},
            {4, 0, 1, 2, 3, 9, 5, 6, 7, 8},
            {5, 9, 8, 7, 6, 0, 4, 3, 2, 1},
            {6, 5, 9, 8, 7, 1, 0, 4, 3, 2},
            {7, 6, 5, 9, 8, 2, 1, 0, 4, 3},
            {8, 7, 6, 5, 9, 3, 2, 1, 0, 4},
            {9, 8, 7, 6, 5, 4, 3, 2, 1, 0}
    };

    private static final int[][] VERHOEFF_P = {
            {0, 1, 2, 3, 4, 5, 6, 7, 8, 9},
            {1, 5, 7, 6, 2, 8, 3, 0, 9, 4},
            {5, 8, 0, 3, 7, 9, 6, 1, 4, 2},
            {8, 9, 1, 6, 0, 4, 3, 5, 2, 7},
            {9, 4, 5, 3, 1, 2, 6, 8, 7, 0},
            {4, 2, 8, 6, 5, 7, 3, 9, 0, 1},
            {2, 7, 9, 3, 8, 0, 6, 4, 1, 5},
            {7, 0, 4, 6, 9, 1, 3, 2, 5, 8}
    };

    private final WalletAccountService walletAccountService;
    private final WalletLedgerService walletLedgerService;
    private final ProfileKycRepository profileKycRepository;
    private final OtpEmailService otpEmailService;
    private final KeycloakAdminService keycloakAdminService;
    private final OtpSmsService otpSmsService;

    public ProfileKycService(
            WalletAccountService walletAccountService,
            WalletLedgerService walletLedgerService,
            ProfileKycRepository profileKycRepository,
            OtpEmailService otpEmailService,
            KeycloakAdminService keycloakAdminService,
            OtpSmsService otpSmsService) {
        this.walletAccountService = walletAccountService;
        this.walletLedgerService = walletLedgerService;
        this.profileKycRepository = profileKycRepository;
        this.otpEmailService = otpEmailService;
        this.keycloakAdminService = keycloakAdminService;
        this.otpSmsService = otpSmsService;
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
                    "Enter a valid 12-digit Aadhaar number (cannot start with 0 or 1).");
        }
        if (!isValidVerhoeff(cleanDigits)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Invalid Aadhaar number checksum.");
        }
        if (!PAN_PATTERN.matcher(cleanPan).matches()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Enter a valid 10-character PAN number (example: ABCDE1234F).");
        }

        AppUser user = walletAccountService.resolveAppUser(currentUser);
        if ("APPROVED".equalsIgnoreCase(user.getKycStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Full KYC is already approved.");
        }

        ContactVerificationResponse verification = profileKycRepository.findContactVerification(user.getId());
        if (verification == null || (!verification.emailVerified() && !verification.mobileVerified())) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY,
                    "Verify your email or mobile number before submitting KYC.");
        }

        String aadhaarChecksum = sha256Hex(cleanDigits);
        String panChecksum = sha256Hex(cleanPan);
        if (profileKycRepository.existsDocumentChecksumForOtherUser(user.getId(), "AADHAAR", aadhaarChecksum)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "This Aadhaar number is already linked to another PayLedger account.");
        }
        if (profileKycRepository.existsDocumentChecksumForOtherUser(user.getId(), "PAN", panChecksum)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "This PAN number is already linked to another PayLedger account.");
        }

        String maskedAadhaar = maskAadhaar(cleanDigits);
        String maskedPan = maskPan(cleanPan);
        long submissionId = profileKycRepository.upsertKycSubmission(
                user.getId(),
                maskedAadhaar,
                aadhaarChecksum,
                maskedPan,
                panChecksum
        );
        profileKycRepository.autoRecommendSubmission(submissionId, AUTO_MAKER_NOTE);
        profileKycRepository.updateUserKycStatusAndTier(user.getId(), "RECOMMENDED", null);

        user.setKycStatus("RECOMMENDED");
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

        return dispatchOtp(user, channel, target, maskedTarget);
    }

    @Transactional
    public ContactVerificationResponse verifyContactOtp(CurrentUser currentUser, VerifyOtpRequest request) {
        String channel = normalizeChannel(request.channel());
        String cleanOtp = normalizeOtp(request.otp());

        AppUser user = walletAccountService.resolveAppUser(currentUser);
        OtpChallengeRow challenge = profileKycRepository.findLatestActiveOtp(user.getId(), channel)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "No active OTP found. Please request a new OTP."));

        validateOtpChallenge(challenge, cleanOtp);

        profileKycRepository.markOtpConsumed(challenge.id());
        profileKycRepository.markContactVerified(user.getId(), channel);
        return profileKycRepository.findContactVerification(user.getId());
    }

    @Transactional
    public SendOtpResponse sendContactChangeOtp(CurrentUser currentUser, SendContactChangeOtpRequest request) {
        String channel = normalizeChannel(request.channel());
        String newValue = normalizeContactValue(channel, request.newValue());
        AppUser user = walletAccountService.resolveAppUser(currentUser);

        ensureChangeAllowed(user, channel, newValue);

        String maskedTarget = "MOBILE".equals(channel) ? maskMobile(newValue) : maskEmail(newValue);
        return dispatchOtp(user, channel, newValue, maskedTarget);
    }

    @Transactional
    public ContactVerificationResponse verifyContactChangeOtp(
            CurrentUser currentUser,
            VerifyContactChangeOtpRequest request) {
        String channel = normalizeChannel(request.channel());
        String newValue = normalizeContactValue(channel, request.newValue());
        String cleanOtp = normalizeOtp(request.otp());
        AppUser user = walletAccountService.resolveAppUser(currentUser);

        ensureChangeAllowed(user, channel, newValue);

        OtpChallengeRow challenge = profileKycRepository
                .findLatestActiveOtpForTarget(user.getId(), channel, newValue)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "No active OTP found for this " + channel.toLowerCase(Locale.ROOT)
                                + ". Please request a new OTP."));

        validateOtpChallenge(challenge, cleanOtp);

        boolean updated = profileKycRepository.updateContactAndMarkVerified(
                user.getId(), channel, newValue, MAX_CONTACT_CHANGES);
        if (!updated) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "You have reached the maximum limit of " + MAX_CONTACT_CHANGES + " "
                            + channel.toLowerCase(Locale.ROOT) + " changes.");
        }

        profileKycRepository.markOtpConsumed(challenge.id());

        if ("EMAIL".equals(channel)) {
            keycloakAdminService.updateUserEmail(user.getRealmName(), user.getKeycloakUserId(), newValue);
        }

        return profileKycRepository.findContactVerification(user.getId());
    }

    private SendOtpResponse dispatchOtp(AppUser user, String channel, String target, String maskedTarget) {
        String otp = String.format("%06d", SECURE_RANDOM.nextInt(1_000_000));
        Instant expiresAt = Instant.now().plusSeconds(OTP_EXPIRY_SECONDS);
        profileKycRepository.createContactOtpChallenge(user.getId(), channel, target, sha256Hex(otp), expiresAt);

        String testOtpCode;
        if ("EMAIL".equals(channel)) {
            otpEmailService.sendEmailOtp(target, user.getName(), otp, OTP_EXPIRY_SECONDS);
            testOtpCode = otpEmailService.isExposeTestOtp() ? otp : null;
        } else {
            otpSmsService.sendMobileOtp(target, otp, OTP_EXPIRY_SECONDS);
            testOtpCode = otpSmsService.isExposeTestOtp() ? otp : null;
        }

        return new SendOtpResponse(channel, maskedTarget, OTP_EXPIRY_SECONDS, testOtpCode);
    }

    private void ensureChangeAllowed(AppUser user, String channel, String newValue) {
        int used = profileKycRepository.getContactChangeCount(user.getId(), channel);
        if (used >= MAX_CONTACT_CHANGES) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "You have reached the maximum limit of " + MAX_CONTACT_CHANGES + " "
                            + channel.toLowerCase(Locale.ROOT) + " changes.");
        }
        String current = "MOBILE".equals(channel) ? user.getMobile() : user.getEmail();
        if (current != null && ("MOBILE".equals(channel)
                ? current.equals(newValue)
                : current.equalsIgnoreCase(newValue))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "New " + channel.toLowerCase(Locale.ROOT) + " must be different from your current one.");
        }
        if (profileKycRepository.existsContactForOtherUser(user.getId(), channel, newValue)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "This " + channel.toLowerCase(Locale.ROOT) + " is already linked to another PayLedger account.");
        }
    }

    private String normalizeOtp(String rawOtp) {
        String cleanOtp = rawOtp == null ? "" : rawOtp.replaceAll("\\D", "");
        if (!OTP_PATTERN.matcher(cleanOtp).matches()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Enter the 6-digit OTP code.");
        }
        return cleanOtp;
    }

    private void validateOtpChallenge(OtpChallengeRow challenge, String cleanOtp) {
        if (Instant.now().isAfter(challenge.expiresAt())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "OTP has expired. Please request a new OTP.");
        }
        if (!MessageDigest.isEqual(
                challenge.otpHash().getBytes(StandardCharsets.UTF_8),
                sha256Hex(cleanOtp).getBytes(StandardCharsets.UTF_8))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid OTP code.");
        }
    }

    private String normalizeContactValue(String channel, String rawValue) {
        String trimmed = rawValue == null ? "" : rawValue.trim();
        if ("MOBILE".equals(channel)) {
            String digits = trimmed.replaceAll("\\D", "");
            if (digits.length() == 12 && digits.startsWith("91")) {
                digits = digits.substring(2);
            }
            if (!MOBILE_PATTERN.matcher(digits).matches()) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "Enter a valid 10-digit Indian mobile number.");
            }
            return digits;
        }
        String normalizedEmail = trimmed.toLowerCase(Locale.ROOT);
        if (!EMAIL_PATTERN.matcher(normalizedEmail).matches()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Enter a valid email address.");
        }
        return normalizedEmail;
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
        return "XXXX-XXXX-" + last4;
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

    static boolean isValidVerhoeff(String digits) {
        int c = 0;
        for (int i = 0; i < digits.length(); i++) {
            int digit = digits.charAt(digits.length() - 1 - i) - '0';
            c = VERHOEFF_D[c][VERHOEFF_P[i % 8][digit]];
        }
        return c == 0;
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
