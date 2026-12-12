package com.bridgelabz.payledger.service;

import com.bridgelabz.payledger.dto.ChangePinRequest;
import com.bridgelabz.payledger.dto.ForgotPinRequest;
import com.bridgelabz.payledger.dto.PinMailOtpRequest;
import com.bridgelabz.payledger.dto.PinOtpVerificationResponse;
import com.bridgelabz.payledger.dto.PinStatusResponse;
import com.bridgelabz.payledger.dto.SendPinOtpResponse;
import com.bridgelabz.payledger.dto.SetPinRequest;
import com.bridgelabz.payledger.dto.VerifyPinOtpRequest;
import com.bridgelabz.payledger.entity.Account;
import com.bridgelabz.payledger.entity.AppUser;
import com.bridgelabz.payledger.entity.PinOtpChallenge;
import com.bridgelabz.payledger.repository.AppUserRepository;
import com.bridgelabz.payledger.repository.PinOtpChallengeRepository;
import com.bridgelabz.payledger.security.CurrentUser;
import com.bridgelabz.payledger.security.KeycloakRealm;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AppPinServiceTest {

    @Mock
    private AppUserRepository appUserRepository;

    @Mock
    private WalletAccountService walletAccountService;

    @Mock
    private PinOtpChallengeRepository pinOtpChallengeRepository;

    @Mock
    private OtpEmailService otpEmailService;

    private AppPinService appPinService;
    private CurrentUser currentUser;
    private AppUser user;
    private Account wallet;

    @BeforeEach
    void setUp() {
        appPinService = new AppPinService(
                appUserRepository,
                walletAccountService,
                pinOtpChallengeRepository,
                otpEmailService
        );
        currentUser = new CurrentUser(
                "sub-1", "customer_test", "customer_test@payledger.local",
                "http://localhost:8180/realms/payledger-customer",
                KeycloakRealm.CUSTOMER, List.of("CUSTOMER"));
        user = new AppUser();
        user.setId(1L);
        user.setUsername("customer_test");
        user.setName("Customer Test");
        user.setEmail("customer_test@payledger.local");
        wallet = new Account();
        wallet.setId(8L);
    }

    @Test
    void setWalletPinStoresBcryptAndBlocksDirectOverwriteWithoutEmailValidation() {
        when(walletAccountService.resolveAppUser(currentUser)).thenReturn(user);
        when(appUserRepository.saveAndFlush(any(AppUser.class))).thenAnswer(inv -> inv.getArgument(0));
        when(walletAccountService.getOrCreateUserWallet(user)).thenReturn(wallet);

        appPinService.setWalletPin(currentUser, new SetPinRequest("5678"));
        assertThat(user.getPinHash()).startsWith("$2");

        PinStatusResponse status = appPinService.getPinStatus(currentUser);
        assertThat(status.pinSet()).isTrue();

        assertThatThrownBy(() -> appPinService.setWalletPin(currentUser, new SetPinRequest("9012")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("already set");
    }

    @Test
    void changeWalletPinRequiresExistingPinAndMailValidation() {
        when(walletAccountService.resolveAppUser(currentUser)).thenReturn(user);
        when(appUserRepository.saveAndFlush(any(AppUser.class))).thenAnswer(inv -> inv.getArgument(0));
        when(walletAccountService.getOrCreateUserWallet(user)).thenReturn(wallet);
        when(pinOtpChallengeRepository.findByUserIdAndPurposeAndConsumedAtIsNull(any(), anyString()))
                .thenReturn(List.of());
        when(pinOtpChallengeRepository.save(any(PinOtpChallenge.class))).thenAnswer(inv -> inv.getArgument(0));

        // Cannot send change-PIN OTP before setting a PIN
        assertThatThrownBy(() -> appPinService.sendChangePinEmailOtp(currentUser, new PinMailOtpRequest("customer_test@payledger.local")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("not configured");

        appPinService.setWalletPin(currentUser, new SetPinRequest("5678"));

        // Mismatched email rejected
        assertThatThrownBy(() -> appPinService.sendChangePinEmailOtp(currentUser, new PinMailOtpRequest("other@payledger.local")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("does not match");

        when(otpEmailService.isExposeTestOtp()).thenReturn(true);
        SendPinOtpResponse otpResponse = appPinService.sendChangePinEmailOtp(
                currentUser, new PinMailOtpRequest("customer_test@payledger.local"));

        assertThat(otpResponse.purpose()).isEqualTo(AppPinService.PURPOSE_CHANGE_PIN);
        assertThat(otpResponse.maskedEmail()).isEqualTo("cu***@payledger.local");
        assertThat(otpResponse.testOtpCode()).matches("^[0-9]{6}$");

        ArgumentCaptor<PinOtpChallenge> challengeCaptor = ArgumentCaptor.forClass(PinOtpChallenge.class);
        verify(pinOtpChallengeRepository).save(challengeCaptor.capture());
        verify(otpEmailService).sendPinVerificationOtp(
                eq("customer_test@payledger.local"),
                eq("Customer Test"),
                eq(otpResponse.testOtpCode()),
                anyInt(),
                eq("Change App PIN")
        );

        PinOtpChallenge savedChallenge = challengeCaptor.getValue();
        when(pinOtpChallengeRepository.findTopByUserIdAndPurposeAndConsumedAtIsNullOrderByIdDesc(
                1L, AppPinService.PURPOSE_CHANGE_PIN)).thenReturn(Optional.of(savedChallenge));

        // Wrong current PIN rejected
        assertThatThrownBy(() -> appPinService.changeWalletPin(
                currentUser,
                new ChangePinRequest("0000", "9012", otpResponse.testOtpCode(), "customer_test@payledger.local")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Current App PIN is incorrect");

        // Wrong OTP rejected
        assertThatThrownBy(() -> appPinService.changeWalletPin(
                currentUser,
                new ChangePinRequest("5678", "9012", "000000", "customer_test@payledger.local")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Invalid email verification OTP");

        // Valid current PIN + email + OTP updates PIN and consumes OTP challenge
        assertThatCode(() -> appPinService.changeWalletPin(
                currentUser,
                new ChangePinRequest("5678", "9012", otpResponse.testOtpCode(), "customer_test@payledger.local")))
                .doesNotThrowAnyException();

        assertThat(savedChallenge.getConsumedAt()).isNotNull();
        assertThatCode(() -> appPinService.verifyTransferPin(user, "9012")).doesNotThrowAnyException();
        assertThatThrownBy(() -> appPinService.verifyTransferPin(user, "5678"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void forgotPinRequiresMailValidationAndResetsPinAfterOtpVerification() {
        user.setPinHash("$2a$10$dummyoldhash");
        when(walletAccountService.resolveAppUser(currentUser)).thenReturn(user);
        when(appUserRepository.saveAndFlush(any(AppUser.class))).thenAnswer(inv -> inv.getArgument(0));
        when(walletAccountService.getOrCreateUserWallet(user)).thenReturn(wallet);
        when(pinOtpChallengeRepository.findByUserIdAndPurposeAndConsumedAtIsNull(any(), anyString()))
                .thenReturn(List.of());
        when(pinOtpChallengeRepository.save(any(PinOtpChallenge.class))).thenAnswer(inv -> inv.getArgument(0));
        when(otpEmailService.isExposeTestOtp()).thenReturn(true);

        SendPinOtpResponse sent = appPinService.sendForgotPinEmailOtp(currentUser, null);
        assertThat(sent.purpose()).isEqualTo(AppPinService.PURPOSE_FORGOT_PIN);
        assertThat(sent.testOtpCode()).matches("^[0-9]{6}$");

        ArgumentCaptor<PinOtpChallenge> challengeCaptor = ArgumentCaptor.forClass(PinOtpChallenge.class);
        verify(pinOtpChallengeRepository).save(challengeCaptor.capture());
        PinOtpChallenge challenge = challengeCaptor.getValue();

        when(pinOtpChallengeRepository.findTopByUserIdAndPurposeAndConsumedAtIsNullOrderByIdDesc(
                1L, AppPinService.PURPOSE_FORGOT_PIN)).thenReturn(Optional.of(challenge));

        PinOtpVerificationResponse verification = appPinService.verifyPinEmailOtp(
                currentUser,
                new VerifyPinOtpRequest("forgot_pin", sent.testOtpCode(), "customer_test@payledger.local"));
        assertThat(verification.verified()).isTrue();
        assertThat(verification.purpose()).isEqualTo(AppPinService.PURPOSE_FORGOT_PIN);
        assertThat(challenge.getConsumedAt()).isNull();

        appPinService.resetForgottenPin(
                currentUser,
                new ForgotPinRequest("4455", sent.testOtpCode(), "customer_test@payledger.local"));

        assertThat(challenge.getConsumedAt()).isNotNull();
        assertThatCode(() -> appPinService.verifyTransferPin(user, "4455")).doesNotThrowAnyException();
    }

    @Test
    void expiredOrLockedOtpChallengeIsRejected() throws Exception {
        when(walletAccountService.resolveAppUser(currentUser)).thenReturn(user);

        PinOtpChallenge expiredChallenge = new PinOtpChallenge();
        expiredChallenge.setUserId(1L);
        expiredChallenge.setPurpose(AppPinService.PURPOSE_FORGOT_PIN);
        expiredChallenge.setEmail("customer_test@payledger.local");
        expiredChallenge.setOtpHash("0".repeat(64));
        expiredChallenge.setExpiresAt(Instant.now().minusSeconds(10));

        when(pinOtpChallengeRepository.findTopByUserIdAndPurposeAndConsumedAtIsNullOrderByIdDesc(
                1L, AppPinService.PURPOSE_FORGOT_PIN)).thenReturn(Optional.of(expiredChallenge));

        assertThatThrownBy(() -> appPinService.resetForgottenPin(
                currentUser,
                new ForgotPinRequest("4455", "123456", "customer_test@payledger.local")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("expired");
        assertThat(expiredChallenge.getConsumedAt()).isNotNull();
    }

    @Test
    void verifyTransferPinRequiresConfiguredPinAndRejectsOmittedOrDefaultPin() throws Exception {
        AppUser transferUser = new AppUser();
        transferUser.setId(1L);

        assertThatThrownBy(() -> appPinService.verifyTransferPin(transferUser, null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("App PIN is not set");
        assertThatThrownBy(() -> appPinService.verifyTransferPin(transferUser, "1234"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("App PIN is not set");

        byte[] digest = MessageDigest.getInstance("SHA-256").digest("4321".getBytes(StandardCharsets.UTF_8));
        transferUser.setPinHash(HexFormat.of().formatHex(digest));
        assertThatThrownBy(() -> appPinService.verifyTransferPin(transferUser, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("App PIN is required");
        assertThatCode(() -> appPinService.verifyTransferPin(transferUser, "4321")).doesNotThrowAnyException();
        assertThatThrownBy(() -> appPinService.verifyTransferPin(transferUser, "1234"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Incorrect App PIN");
    }
}
