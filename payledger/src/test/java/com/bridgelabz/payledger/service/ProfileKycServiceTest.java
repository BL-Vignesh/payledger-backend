package com.bridgelabz.payledger.service;

import com.bridgelabz.payledger.dto.ProfileKycDtos.ContactVerificationResponse;
import com.bridgelabz.payledger.dto.ProfileKycDtos.DecideKycRequest;
import com.bridgelabz.payledger.dto.ProfileKycDtos.SendContactChangeOtpRequest;
import com.bridgelabz.payledger.dto.ProfileKycDtos.SendOtpRequest;
import com.bridgelabz.payledger.dto.ProfileKycDtos.SendOtpResponse;
import com.bridgelabz.payledger.dto.ProfileKycDtos.SubmitKycRequest;
import com.bridgelabz.payledger.dto.ProfileKycDtos.SubmitKycResponse;
import com.bridgelabz.payledger.dto.ProfileKycDtos.VerifyContactChangeOtpRequest;
import com.bridgelabz.payledger.dto.ProfileKycDtos.VerifyOtpRequest;
import com.bridgelabz.payledger.dto.WalletSummaryResponse;
import com.bridgelabz.payledger.entity.AppUser;
import com.bridgelabz.payledger.repository.ProfileKycRepository;
import com.bridgelabz.payledger.repository.ProfileKycRepository.KycSubmissionRow;
import com.bridgelabz.payledger.repository.ProfileKycRepository.OtpChallengeRow;
import com.bridgelabz.payledger.security.CurrentUser;
import com.bridgelabz.payledger.security.KeycloakRealm;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ProfileKycServiceTest {

    @Mock
    private WalletAccountService walletAccountService;

    @Mock
    private WalletLedgerService walletLedgerService;

    @Mock
    private ProfileKycRepository profileKycRepository;

    @Mock
    private OtpEmailService otpEmailService;

    @Mock
    private KeycloakAdminService keycloakAdminService;

    @Mock
    private OtpSmsService otpSmsService;

    private ProfileKycService profileKycService;
    private CurrentUser customer;

    @BeforeEach
    void setUp() {
        profileKycService = new ProfileKycService(
                walletAccountService,
                walletLedgerService,
                profileKycRepository,
                otpEmailService,
                keycloakAdminService,
                otpSmsService);
        customer = new CurrentUser(
                "sub-1", "ravi", "ravi@payledger.in",
                "http://localhost:8180/realms/payledger-customer",
                KeycloakRealm.CUSTOMER, List.of("CUSTOMER"));
    }

    @Test
    void submitKyc_validatesMasksAndUpdatesStatus() {
        AppUser user = new AppUser();
        user.setId(7L);
        user.setName("Ravi Kumar");
        user.setEmail("ravi@payledger.in");
        user.setKycStatus("NOT_STARTED");
        user.setTierCode("BASIC");

        when(walletAccountService.resolveAppUser(customer)).thenReturn(user);
        when(profileKycRepository.findContactVerification(7L))
                .thenReturn(new ContactVerificationResponse(false, true, null, "2026-12-09T10:00:00Z"));
        when(profileKycRepository.upsertKycSubmission(eq(7L), anyString(), anyString(), anyString(), anyString()))
                .thenReturn(1L);
        when(profileKycRepository.findLatestKycByUserId(7L)).thenReturn(Optional.of(
                new KycSubmissionRow(1L, "RECOMMENDED", "XXXX-XXXX-0019", "AB*****4F", "2026-12-09T10:00:00Z", null, null, null)));
        when(walletLedgerService.getWalletSummary(customer)).thenReturn(null);

        SubmitKycResponse res = profileKycService.submitKyc(
                customer, new SubmitKycRequest("9999 9999 0019", "abcde1234f"));

        assertThat(res.kyc().maskedAadhaar()).isEqualTo("XXXX-XXXX-0019");
        assertThat(res.kyc().maskedPan()).isEqualTo("AB*****4F");
        assertThat(res.kyc().kycStatus()).isEqualTo("RECOMMENDED");
        verify(profileKycRepository).autoRecommendSubmission(eq(1L), anyString());
        verify(profileKycRepository).updateUserKycStatusAndTier(7L, "RECOMMENDED", null);
    }

    @Test
    void submitKyc_rejectsInvalidAadhaar() {
        assertThatThrownBy(() -> profileKycService.submitKyc(
                customer, new SubmitKycRequest("123456789012", "ABCDE1234F")))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode())
                        .isEqualTo(HttpStatus.BAD_REQUEST));

        assertThatThrownBy(() -> profileKycService.submitKyc(
                customer, new SubmitKycRequest("9999999900191234", "ABCDE1234F")))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode())
                        .isEqualTo(HttpStatus.BAD_REQUEST));
    }

    @Test
    void submitKyc_rejectsInvalidVerhoeffChecksum() {
        assertThatThrownBy(() -> profileKycService.submitKyc(
                customer, new SubmitKycRequest("999999990018", "ABCDE1234F")))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode())
                        .isEqualTo(HttpStatus.BAD_REQUEST));
    }

    @Test
    void submitKyc_rejectsWhenContactNotVerified() {
        AppUser user = new AppUser();
        user.setId(7L);
        user.setKycStatus("NOT_STARTED");

        when(walletAccountService.resolveAppUser(customer)).thenReturn(user);
        when(profileKycRepository.findContactVerification(7L))
                .thenReturn(new ContactVerificationResponse(false, false, null, null));

        assertThatThrownBy(() -> profileKycService.submitKyc(
                customer, new SubmitKycRequest("999999990019", "ABCDE1234F")))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode())
                        .isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY));
    }

    @Test
    void submitKyc_rejectsDuplicateAadhaarOrPan() {
        AppUser user = new AppUser();
        user.setId(7L);
        user.setKycStatus("NOT_STARTED");

        when(walletAccountService.resolveAppUser(customer)).thenReturn(user);
        when(profileKycRepository.findContactVerification(7L))
                .thenReturn(new ContactVerificationResponse(true, false, "2026-12-09T10:00:00Z", null));
        when(profileKycRepository.existsDocumentChecksumForOtherUser(eq(7L), eq("AADHAAR"), anyString()))
                .thenReturn(true);

        assertThatThrownBy(() -> profileKycService.submitKyc(
                customer, new SubmitKycRequest("999999990019", "ABCDE1234F")))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode())
                        .isEqualTo(HttpStatus.CONFLICT));
    }

    @Test
    void sendAndVerifyContactOtp_marksEmailVerified() {
        AppUser user = new AppUser();
        user.setId(7L);
        user.setName("Ravi Kumar");
        user.setEmail("ravi@payledger.in");

        when(walletAccountService.resolveAppUser(customer)).thenReturn(user);
        when(otpEmailService.isExposeTestOtp()).thenReturn(false);

        SendOtpResponse sent = profileKycService.sendContactOtp(customer, new SendOtpRequest("EMAIL"));
        assertThat(sent.channel()).isEqualTo("EMAIL");
        assertThat(sent.testOtpCode()).isNull();

        ArgumentCaptor<String> otpCaptor = ArgumentCaptor.forClass(String.class);
        verify(otpEmailService).sendEmailOtp(eq("ravi@payledger.in"), eq("Ravi Kumar"), otpCaptor.capture(), eq(300));
        assertThat(otpCaptor.getValue()).matches("\\d{6}");

        ArgumentCaptor<String> hashCaptor = ArgumentCaptor.forClass(String.class);
        verify(profileKycRepository).createContactOtpChallenge(
                eq(7L), eq("EMAIL"), eq("ravi@payledger.in"), hashCaptor.capture(), any());

        when(profileKycRepository.findLatestActiveOtp(7L, "EMAIL"))
                .thenReturn(Optional.of(new OtpChallengeRow(10L, hashCaptor.getValue(), Instant.now().plusSeconds(120))));
        when(profileKycRepository.findContactVerification(7L))
                .thenReturn(new ContactVerificationResponse(false, true, null, "2026-12-09T10:05:00Z"));

        ContactVerificationResponse verified = profileKycService.verifyContactOtp(
                customer, new VerifyOtpRequest("EMAIL", otpCaptor.getValue()));

        assertThat(verified.emailVerified()).isTrue();
        verify(profileKycRepository).markOtpConsumed(10L);
        verify(profileKycRepository).markContactVerified(7L, "EMAIL");
    }

    @Test
    void sendAndVerifyContactOtp_marksMobileVerified() {
        AppUser user = new AppUser();
        user.setId(7L);
        user.setName("Ravi Kumar");
        user.setMobile("9876543210");

        when(walletAccountService.resolveAppUser(customer)).thenReturn(user);
        when(otpSmsService.isExposeTestOtp()).thenReturn(false);

        SendOtpResponse sent = profileKycService.sendContactOtp(customer, new SendOtpRequest("MOBILE"));
        assertThat(sent.channel()).isEqualTo("MOBILE");
        assertThat(sent.testOtpCode()).isNull();

        ArgumentCaptor<String> otpCaptor = ArgumentCaptor.forClass(String.class);
        verify(otpSmsService).sendMobileOtp(eq("9876543210"), otpCaptor.capture(), eq(300));
        assertThat(otpCaptor.getValue()).matches("\\d{6}");

        ArgumentCaptor<String> hashCaptor = ArgumentCaptor.forClass(String.class);
        verify(profileKycRepository).createContactOtpChallenge(
                eq(7L), eq("MOBILE"), eq("9876543210"), hashCaptor.capture(), any());

        when(profileKycRepository.findLatestActiveOtp(7L, "MOBILE"))
                .thenReturn(Optional.of(new OtpChallengeRow(11L, hashCaptor.getValue(), Instant.now().plusSeconds(120))));
        when(profileKycRepository.findContactVerification(7L))
                .thenReturn(new ContactVerificationResponse(true, false, "2026-12-15T06:30:00Z", null));

        ContactVerificationResponse verified = profileKycService.verifyContactOtp(
                customer, new VerifyOtpRequest("MOBILE", otpCaptor.getValue()));

        assertThat(verified.mobileVerified()).isTrue();
        verify(profileKycRepository).markOtpConsumed(11L);
        verify(profileKycRepository).markContactVerified(7L, "MOBILE");
    }

    @Test
    void decideOpsKyc_upgradesTierToFullOnApprove() {
        CurrentUser staff = new CurrentUser(
                "staff-1", "ops_sup", "ops@payledger.in",
                "http://localhost:8180/realms/payledger-staff",
                KeycloakRealm.STAFF, List.of("OPERATIONS_CHECKER"));

        when(profileKycRepository.decideKycSubmission(5L, "APPROVED", "ops_sup", "Verified"))
                .thenReturn(Optional.of(7L));

        profileKycService.decideOpsKyc(5L, staff, new DecideKycRequest("APPROVE", "Verified"));

        verify(profileKycRepository).updateUserKycStatusAndTier(7L, "APPROVED", "FULL");
    }

    @Test
    void sendAndVerifyContactChangeOtp_updatesEmailAndSyncsKeycloak() {
        AppUser user = new AppUser();
        user.setId(7L);
        user.setName("Ravi Kumar");
        user.setEmail("ravi@payledger.in");
        user.setRealmName("payledger-customer");
        user.setKeycloakUserId("kc-7");

        when(walletAccountService.resolveAppUser(customer)).thenReturn(user);
        when(profileKycRepository.getContactChangeCount(7L, "EMAIL")).thenReturn(0);
        when(profileKycRepository.existsContactForOtherUser(7L, "EMAIL", "new.ravi@payledger.in")).thenReturn(false);
        when(otpEmailService.isExposeTestOtp()).thenReturn(false);

        SendOtpResponse sent = profileKycService.sendContactChangeOtp(
                customer, new SendContactChangeOtpRequest("EMAIL", "New.Ravi@payledger.in"));
        assertThat(sent.channel()).isEqualTo("EMAIL");
        assertThat(sent.testOtpCode()).isNull();

        ArgumentCaptor<String> otpCaptor = ArgumentCaptor.forClass(String.class);
        verify(otpEmailService).sendEmailOtp(eq("new.ravi@payledger.in"), eq("Ravi Kumar"), otpCaptor.capture(), eq(300));

        ArgumentCaptor<String> hashCaptor = ArgumentCaptor.forClass(String.class);
        verify(profileKycRepository).createContactOtpChallenge(
                eq(7L), eq("EMAIL"), eq("new.ravi@payledger.in"), hashCaptor.capture(), any());

        when(profileKycRepository.findLatestActiveOtpForTarget(7L, "EMAIL", "new.ravi@payledger.in"))
                .thenReturn(Optional.of(new OtpChallengeRow(20L, hashCaptor.getValue(), Instant.now().plusSeconds(120))));
        when(profileKycRepository.updateContactAndMarkVerified(7L, "EMAIL", "new.ravi@payledger.in", 3))
                .thenReturn(true);
        when(profileKycRepository.findContactVerification(7L))
                .thenReturn(new ContactVerificationResponse(
                        false, true, null, "2026-12-15T10:00:00Z", 0, 3, 1, 2, 3));

        ContactVerificationResponse verified = profileKycService.verifyContactChangeOtp(
                customer, new VerifyContactChangeOtpRequest("EMAIL", "new.ravi@payledger.in", otpCaptor.getValue()));

        assertThat(verified.emailVerified()).isTrue();
        assertThat(verified.emailChangesUsed()).isEqualTo(1);
        assertThat(verified.emailChangesRemaining()).isEqualTo(2);
        verify(profileKycRepository).markOtpConsumed(20L);
        verify(keycloakAdminService).updateUserEmail("payledger-customer", "kc-7", "new.ravi@payledger.in");
    }

    @Test
    void sendAndVerifyContactChangeOtp_updatesMobileInTestMode() {
        AppUser user = new AppUser();
        user.setId(7L);
        user.setMobile("9876543210");

        when(walletAccountService.resolveAppUser(customer)).thenReturn(user);
        when(profileKycRepository.getContactChangeCount(7L, "MOBILE")).thenReturn(1);
        when(profileKycRepository.existsContactForOtherUser(7L, "MOBILE", "9123456789")).thenReturn(false);
        when(otpSmsService.isExposeTestOtp()).thenReturn(true);

        SendOtpResponse sent = profileKycService.sendContactChangeOtp(
                customer, new SendContactChangeOtpRequest("MOBILE", "+91 91234-56789"));
        assertThat(sent.channel()).isEqualTo("MOBILE");
        assertThat(sent.testOtpCode()).matches("\\d{6}");

        ArgumentCaptor<String> hashCaptor = ArgumentCaptor.forClass(String.class);
        verify(profileKycRepository).createContactOtpChallenge(
                eq(7L), eq("MOBILE"), eq("9123456789"), hashCaptor.capture(), any());

        when(profileKycRepository.findLatestActiveOtpForTarget(7L, "MOBILE", "9123456789"))
                .thenReturn(Optional.of(new OtpChallengeRow(21L, hashCaptor.getValue(), Instant.now().plusSeconds(120))));
        when(profileKycRepository.updateContactAndMarkVerified(7L, "MOBILE", "9123456789", 3))
                .thenReturn(true);
        when(profileKycRepository.findContactVerification(7L))
                .thenReturn(new ContactVerificationResponse(
                        true, false, "2026-12-15T10:00:00Z", null, 2, 1, 0, 3, 3));

        ContactVerificationResponse verified = profileKycService.verifyContactChangeOtp(
                customer, new VerifyContactChangeOtpRequest("MOBILE", "9123456789", sent.testOtpCode()));

        assertThat(verified.mobileVerified()).isTrue();
        assertThat(verified.mobileChangesUsed()).isEqualTo(2);
        assertThat(verified.mobileChangesRemaining()).isEqualTo(1);
    }

    @Test
    void sendContactChangeOtp_rejectsWhenLimitReachedOrDuplicate() {
        AppUser user = new AppUser();
        user.setId(7L);
        user.setEmail("ravi@payledger.in");
        user.setMobile("9876543210");

        when(walletAccountService.resolveAppUser(customer)).thenReturn(user);
        when(profileKycRepository.getContactChangeCount(7L, "EMAIL")).thenReturn(3);

        assertThatThrownBy(() -> profileKycService.sendContactChangeOtp(
                customer, new SendContactChangeOtpRequest("EMAIL", "other@payledger.in")))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode())
                        .isEqualTo(HttpStatus.BAD_REQUEST));

        when(profileKycRepository.getContactChangeCount(7L, "MOBILE")).thenReturn(0);
        when(profileKycRepository.existsContactForOtherUser(7L, "MOBILE", "9988776655")).thenReturn(true);

        assertThatThrownBy(() -> profileKycService.sendContactChangeOtp(
                customer, new SendContactChangeOtpRequest("MOBILE", "9988776655")))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode())
                        .isEqualTo(HttpStatus.CONFLICT));
    }
}
