package com.bridgelabz.payledger.service;

import com.bridgelabz.payledger.dto.ChangePinRequest;
import com.bridgelabz.payledger.dto.ForgotPinRequest;
import com.bridgelabz.payledger.dto.PinMailOtpRequest;
import com.bridgelabz.payledger.dto.PinOtpVerificationResponse;
import com.bridgelabz.payledger.dto.PinStatusResponse;
import com.bridgelabz.payledger.dto.SendPinOtpResponse;
import com.bridgelabz.payledger.dto.SetPinRequest;
import com.bridgelabz.payledger.dto.VerifyPinOtpRequest;
import com.bridgelabz.payledger.dto.WalletSummaryResponse;
import com.bridgelabz.payledger.entity.Account;
import com.bridgelabz.payledger.entity.AppUser;
import com.bridgelabz.payledger.entity.PinOtpChallenge;
import com.bridgelabz.payledger.repository.AppUserRepository;
import com.bridgelabz.payledger.repository.PinOtpChallengeRepository;
import com.bridgelabz.payledger.security.CurrentUser;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Single-responsibility service for wallet App PIN setup, email-OTP-verified Change PIN
 * and Forgot PIN workflows, BCrypt hashing, and transfer verification.
 */
@Service
public class AppPinService {

    public static final String PURPOSE_CHANGE_PIN = "CHANGE_PIN";
    public static final String PURPOSE_FORGOT_PIN = "FORGOT_PIN";

    private static final int OTP_EXPIRY_SECONDS = 300;
    private static final int MAX_OTP_ATTEMPTS = 5;
    private static final Pattern EMAIL_PATTERN = Pattern.compile("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$");
    private static final Pattern OTP_PATTERN = Pattern.compile("^[0-9]{6}$");
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private final AppUserRepository appUserRepository;
    private final WalletAccountService walletAccountService;
    private final PinOtpChallengeRepository pinOtpChallengeRepository;
    private final OtpEmailService otpEmailService;
    private final PasswordEncoder passwordEncoder;

    public AppPinService(
            AppUserRepository appUserRepository,
            WalletAccountService walletAccountService,
            PinOtpChallengeRepository pinOtpChallengeRepository,
            OtpEmailService otpEmailService
    ) {
        this.appUserRepository = appUserRepository;
        this.walletAccountService = walletAccountService;
        this.pinOtpChallengeRepository = pinOtpChallengeRepository;
        this.otpEmailService = otpEmailService;
        this.passwordEncoder = new BCryptPasswordEncoder();
    }

    @Transactional(readOnly = true)
    public PinStatusResponse getPinStatus(CurrentUser currentUser) {
        AppUser user = walletAccountService.resolveAppUser(currentUser);
        return new PinStatusResponse(StringUtils.hasText(user.getPinHash()));
    }

    @Transactional
    public WalletSummaryResponse setWalletPin(CurrentUser currentUser, SetPinRequest request) {
        AppUser user = walletAccountService.resolveAppUser(currentUser);
        if (StringUtils.hasText(user.getPinHash())) {
            throw new IllegalStateException(
                    "App PIN is already set. Use Change PIN or Forgot PIN with email verification."
            );
        }
        return savePinAndReturnSummary(user, request.pin());
    }

    @Transactional
    public SendPinOtpResponse sendChangePinEmailOtp(CurrentUser currentUser, PinMailOtpRequest request) {
        AppUser user = walletAccountService.resolveAppUser(currentUser);
        requireExistingPin(user);
        String email = resolveAndValidateEmail(user, request != null ? request.email() : null);
        return dispatchPinOtp(user, PURPOSE_CHANGE_PIN, "Change App PIN", email);
    }

    @Transactional
    public SendPinOtpResponse sendForgotPinEmailOtp(CurrentUser currentUser, PinMailOtpRequest request) {
        AppUser user = walletAccountService.resolveAppUser(currentUser);
        String email = resolveAndValidateEmail(user, request != null ? request.email() : null);
        return dispatchPinOtp(user, PURPOSE_FORGOT_PIN, "Forgot App PIN", email);
    }

    @Transactional(noRollbackFor = IllegalArgumentException.class)
    public PinOtpVerificationResponse verifyPinEmailOtp(CurrentUser currentUser, VerifyPinOtpRequest request) {
        AppUser user = walletAccountService.resolveAppUser(currentUser);
        String purpose = normalizePurpose(request.purpose());
        String email = resolveAndValidateEmail(user, request.email());

        PinOtpChallenge challenge = validateActiveOtpChallenge(user.getId(), purpose, email, request.otp());
        Instant now = Instant.now();
        if (challenge.getVerifiedAt() == null) {
            challenge.setVerifiedAt(now);
            pinOtpChallengeRepository.save(challenge);
        }
        return new PinOtpVerificationResponse(
                true,
                purpose,
                maskEmail(challenge.getEmail()),
                challenge.getVerifiedAt().toString(),
                challenge.getExpiresAt().toString()
        );
    }

    @Transactional(noRollbackFor = IllegalArgumentException.class)
    public WalletSummaryResponse changeWalletPin(CurrentUser currentUser, ChangePinRequest request) {
        AppUser user = walletAccountService.resolveAppUser(currentUser);
        requireExistingPin(user);

        String currentPin = request.currentPin().trim();
        String newPin = request.newPin().trim();
        if (!matchesStoredPin(currentPin, user.getPinHash())) {
            throw new IllegalArgumentException("Current App PIN is incorrect");
        }
        if (newPin.equals(currentPin)) {
            throw new IllegalArgumentException("New App PIN must be different from current App PIN");
        }

        String email = resolveAndValidateEmail(user, request.email());
        PinOtpChallenge challenge = validateActiveOtpChallenge(user.getId(), PURPOSE_CHANGE_PIN, email, request.otp());
        consumeOtpChallenge(challenge);

        return savePinAndReturnSummary(user, newPin);
    }

    @Transactional(noRollbackFor = IllegalArgumentException.class)
    public WalletSummaryResponse resetForgottenPin(CurrentUser currentUser, ForgotPinRequest request) {
        AppUser user = walletAccountService.resolveAppUser(currentUser);
        String email = resolveAndValidateEmail(user, request.email());

        PinOtpChallenge challenge = validateActiveOtpChallenge(user.getId(), PURPOSE_FORGOT_PIN, email, request.otp());
        consumeOtpChallenge(challenge);

        return savePinAndReturnSummary(user, request.newPin());
    }

    /**
     * Verifies the transfer confirmation PIN against the sender's configured App PIN hash.
     * Requires the sender to have set an App PIN and supply a matching PIN.
     */
    public void verifyTransferPin(AppUser sender, String rawPin) {
        if (!StringUtils.hasText(sender.getPinHash())) {
            throw new IllegalStateException("App PIN is not set. Please set your App PIN before sending money.");
        }
        if (!StringUtils.hasText(rawPin)) {
            throw new IllegalArgumentException("App PIN is required to send money.");
        }
        if (!matchesStoredPin(rawPin.trim(), sender.getPinHash())) {
            throw new IllegalArgumentException("Incorrect App PIN");
        }
    }

    private WalletSummaryResponse savePinAndReturnSummary(AppUser user, String rawPin) {
        user.setPinHash(passwordEncoder.encode(rawPin.trim()));
        user = appUserRepository.saveAndFlush(user);
        Account wallet = walletAccountService.getOrCreateUserWallet(user);
        return walletAccountService.buildWalletSummary(user, wallet);
    }

    private SendPinOtpResponse dispatchPinOtp(AppUser user, String purpose, String purposeLabel, String email) {
        Instant now = Instant.now();
        List<PinOtpChallenge> activeChallenges =
                pinOtpChallengeRepository.findByUserIdAndPurposeAndConsumedAtIsNull(user.getId(), purpose);
        if (!activeChallenges.isEmpty()) {
            activeChallenges.forEach(existing -> existing.setConsumedAt(now));
            pinOtpChallengeRepository.saveAll(activeChallenges);
        }

        String otp = String.format("%06d", SECURE_RANDOM.nextInt(1_000_000));
        PinOtpChallenge challenge = new PinOtpChallenge();
        challenge.setUserId(user.getId());
        challenge.setPurpose(purpose);
        challenge.setEmail(email);
        challenge.setOtpHash(sha256Hex(otp));
        challenge.setExpiresAt(now.plusSeconds(OTP_EXPIRY_SECONDS));
        pinOtpChallengeRepository.save(challenge);

        otpEmailService.sendPinVerificationOtp(email, user.getName(), otp, OTP_EXPIRY_SECONDS, purposeLabel);
        String testOtpCode = otpEmailService.isExposeTestOtp() ? otp : null;
        return new SendPinOtpResponse(purpose, maskEmail(email), OTP_EXPIRY_SECONDS, testOtpCode);
    }

    private PinOtpChallenge validateActiveOtpChallenge(
            Long userId,
            String purpose,
            String validatedEmail,
            String rawOtp
    ) {
        String cleanOtp = rawOtp != null ? rawOtp.trim() : "";
        if (!OTP_PATTERN.matcher(cleanOtp).matches()) {
            throw new IllegalArgumentException("Enter a valid 6-digit email OTP code");
        }

        PinOtpChallenge challenge = pinOtpChallengeRepository
                .findTopByUserIdAndPurposeAndConsumedAtIsNullOrderByIdDesc(userId, purpose)
                .orElseThrow(() -> new IllegalArgumentException(
                        "No active email OTP found for " + purpose + ". Please request a new OTP."
                ));

        Instant now = Instant.now();
        if (now.isAfter(challenge.getExpiresAt())) {
            challenge.setConsumedAt(now);
            pinOtpChallengeRepository.save(challenge);
            throw new IllegalArgumentException("Email OTP has expired. Please request a new OTP.");
        }
        if (!challenge.getEmail().equalsIgnoreCase(validatedEmail)) {
            throw new IllegalArgumentException("Email does not match the OTP recipient address.");
        }
        if (challenge.getFailedAttempts() >= MAX_OTP_ATTEMPTS) {
            challenge.setConsumedAt(now);
            pinOtpChallengeRepository.save(challenge);
            throw new IllegalArgumentException("Maximum OTP verification attempts exceeded. Please request a new OTP.");
        }

        if (!MessageDigest.isEqual(
                challenge.getOtpHash().getBytes(StandardCharsets.UTF_8),
                sha256Hex(cleanOtp).getBytes(StandardCharsets.UTF_8))) {
            int attempts = challenge.getFailedAttempts() + 1;
            challenge.setFailedAttempts(attempts);
            if (attempts >= MAX_OTP_ATTEMPTS) {
                challenge.setConsumedAt(now);
            }
            pinOtpChallengeRepository.save(challenge);
            throw new IllegalArgumentException("Invalid email verification OTP.");
        }

        return challenge;
    }

    private void consumeOtpChallenge(PinOtpChallenge challenge) {
        Instant now = Instant.now();
        if (challenge.getVerifiedAt() == null) {
            challenge.setVerifiedAt(now);
        }
        challenge.setConsumedAt(now);
        pinOtpChallengeRepository.save(challenge);
    }

    private static void requireExistingPin(AppUser user) {
        if (!StringUtils.hasText(user.getPinHash())) {
            throw new IllegalStateException("App PIN is not configured yet. Please set your App PIN first.");
        }
    }

    private static String resolveAndValidateEmail(AppUser user, String providedEmail) {
        if (!StringUtils.hasText(user.getEmail())) {
            throw new IllegalArgumentException("No registered email address found on your account.");
        }
        String registeredEmail = user.getEmail().trim().toLowerCase(Locale.ROOT);
        if (!EMAIL_PATTERN.matcher(registeredEmail).matches()) {
            throw new IllegalArgumentException("Registered account email address is invalid.");
        }
        if (providedEmail != null) {
            String candidate = providedEmail.trim().toLowerCase(Locale.ROOT);
            if (candidate.isEmpty() || !EMAIL_PATTERN.matcher(candidate).matches()) {
                throw new IllegalArgumentException("Enter a valid email address.");
            }
            if (!candidate.equals(registeredEmail)) {
                throw new IllegalArgumentException("Entered email does not match your registered account email.");
            }
        }
        return registeredEmail;
    }

    private static String normalizePurpose(String rawPurpose) {
        if (!StringUtils.hasText(rawPurpose)) {
            throw new IllegalArgumentException("Purpose is required (CHANGE_PIN or FORGOT_PIN).");
        }
        String normalized = rawPurpose.trim().toUpperCase(Locale.ROOT);
        if (!PURPOSE_CHANGE_PIN.equals(normalized) && !PURPOSE_FORGOT_PIN.equals(normalized)) {
            throw new IllegalArgumentException("Purpose must be CHANGE_PIN or FORGOT_PIN.");
        }
        return normalized;
    }

    private static String maskEmail(String email) {
        int atIdx = email.indexOf('@');
        if (atIdx <= 1) {
            return "***" + (atIdx >= 0 ? email.substring(atIdx) : "");
        }
        String local = email.substring(0, atIdx);
        String prefix = local.length() <= 2 ? local.substring(0, 1) : local.substring(0, 2);
        return prefix + "***" + email.substring(atIdx);
    }

    private boolean matchesStoredPin(String candidate, String storedHash) {
        if (storedHash.startsWith("$2a$") || storedHash.startsWith("$2b$") || storedHash.startsWith("$2y$")) {
            return passwordEncoder.matches(candidate, storedHash);
        }
        // Backward compatibility for existing SHA-256 or plain test hashes prior to BCrypt rotation
        return sha256Hex(candidate).equalsIgnoreCase(storedHash) || candidate.equals(storedHash);
    }

    private static String sha256Hex(String text) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (Exception ex) {
            throw new IllegalStateException("SHA-256 hashing unavailable", ex);
        }
    }
}
