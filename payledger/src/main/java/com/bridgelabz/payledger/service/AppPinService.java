package com.bridgelabz.payledger.service;

import com.bridgelabz.payledger.dto.PinStatusResponse;
import com.bridgelabz.payledger.dto.SetPinRequest;
import com.bridgelabz.payledger.dto.WalletSummaryResponse;
import com.bridgelabz.payledger.entity.Account;
import com.bridgelabz.payledger.entity.AppUser;
import com.bridgelabz.payledger.repository.AppUserRepository;
import com.bridgelabz.payledger.security.CurrentUser;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;

/**
 * Single-responsibility service for wallet App PIN configuration, BCrypt hashing,
 * rotation checks, and transfer verification.
 */
@Service
public class AppPinService {

    private static final String DEFAULT_TEST_PIN = "1234";

    private final AppUserRepository appUserRepository;
    private final WalletAccountService walletAccountService;
    private final PasswordEncoder passwordEncoder;

    public AppPinService(
            AppUserRepository appUserRepository,
            WalletAccountService walletAccountService
    ) {
        this.appUserRepository = appUserRepository;
        this.walletAccountService = walletAccountService;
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
            if (!StringUtils.hasText(request.currentPin())
                    || !matchesStoredPin(request.currentPin().trim(), user.getPinHash())) {
                throw new IllegalArgumentException("Current App PIN is incorrect");
            }
        }
        user.setPinHash(passwordEncoder.encode(request.pin().trim()));
        user = appUserRepository.saveAndFlush(user);
        Account wallet = walletAccountService.getOrCreateUserWallet(user);
        return walletAccountService.buildWalletSummary(user, wallet);
    }

    /**
     * Verifies the transfer confirmation PIN when supplied by the client.
     * Supports omitted PINs for dev frontend compatibility, BCrypt hashes, legacy SHA-256 hashes,
     * and the test-mode default PIN ("1234") when no custom PIN has been configured.
     */
    public void verifyTransferPin(AppUser sender, String rawPin) {
        if (!StringUtils.hasText(rawPin)) {
            return;
        }
        String candidate = rawPin.trim();
        if (StringUtils.hasText(sender.getPinHash())) {
            if (!matchesStoredPin(candidate, sender.getPinHash())) {
                throw new IllegalArgumentException("Incorrect App PIN");
            }
            return;
        }
        if (!DEFAULT_TEST_PIN.equals(candidate)) {
            throw new IllegalArgumentException("Incorrect App PIN. Use 1234 in test mode.");
        }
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
