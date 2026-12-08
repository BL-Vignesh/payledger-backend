package com.bridgelabz.payledger.wallet.service;

import com.bridgelabz.payledger.ledger.LedgerDtos.JournalEntrySummaryDto;
import com.bridgelabz.payledger.ledger.service.LedgerService;
import com.bridgelabz.payledger.user.AppUser;
import com.bridgelabz.payledger.user.AppUserRepository;
import com.bridgelabz.payledger.wallet.WalletDtos.MerchantPayeeDto;
import com.bridgelabz.payledger.wallet.WalletDtos.PayMerchantResponse;
import com.bridgelabz.payledger.wallet.WalletDtos.TransferRequest;
import com.bridgelabz.payledger.wallet.WalletDtos.WalletSummaryDto;
import com.bridgelabz.payledger.wallet.repository.WalletRepository;
import com.bridgelabz.payledger.wallet.repository.WalletRepository.AccountSnapshotRow;
import com.bridgelabz.payledger.wallet.repository.WalletRepository.MerchantAccountRow;
import com.bridgelabz.payledger.wallet.repository.WalletRepository.TierRow;
import com.bridgelabz.payledger.wallet.repository.WalletRepository.TransferPostResult;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class WalletServiceImplTest {

    @Mock
    private AppUserRepository appUserRepository;

    @Mock
    private LedgerService ledgerService;

    @Mock
    private WalletRepository walletRepository;

    private WalletServiceImpl walletService;

    @BeforeEach
    void setUp() {
        walletService = new WalletServiceImpl(appUserRepository, ledgerService, walletRepository);
    }

    @Test
    void getWalletSummary_computesAvailableBalanceAndLimits() {
        AppUser user = new AppUser();
        user.setId(7L);
        user.setName("Ravi Kumar");
        user.setEmail("ravi@payledger.in");
        user.setMobile("9876543288");
        user.setTierCode("BASIC");
        user.setKycStatus("NOT_STARTED");

        when(appUserRepository.findByEmailIgnoreCase("ravi@payledger.in")).thenReturn(Optional.of(user));
        when(walletRepository.findUserWalletSnapshot(7L))
                .thenReturn(new AccountSnapshotRow(10L, "AC10007", "ACTIVE", 150_000L, "2026-12-03T05:00:00Z"));
        when(walletRepository.findTierByCode("BASIC"))
                .thenReturn(new TierRow("BASIC", "Basic (min KYC)", 1_000_000L, 1_000_000L, 0L, 10, false));
        when(walletRepository.sumActiveHolds(10L)).thenReturn(25_000L);
        when(walletRepository.sumMonthlyCapturedTopups(7L)).thenReturn(150_000L);
        when(walletRepository.sumP2pSentToday(10L)).thenReturn(0L);
        when(walletRepository.countTransfersToday(10L)).thenReturn(0);

        WalletSummaryDto summary = walletService.getWalletSummary(
                new TestingAuthenticationToken("ravi@payledger.in", null, "ROLE_CUSTOMER"));

        assertThat(summary.walletId()).isEqualTo("AC10007");
        assertThat(summary.ledgerBalancePaise()).isEqualTo(150_000L);
        assertThat(summary.heldAmountPaise()).isEqualTo(25_000L);
        assertThat(summary.availableBalancePaise()).isEqualTo(125_000L);
        assertThat(summary.maskedMobile()).isEqualTo("98•••••288");
        verify(ledgerService).ensureUserWalletAccount(7L, "Ravi Kumar");
    }

    @Test
    void getRecentTransactions_clampsLimitBetween1And50() {
        AppUser user = new AppUser();
        user.setId(7L);
        user.setName("Ravi Kumar");
        user.setEmail("ravi@payledger.in");

        when(appUserRepository.findByEmailIgnoreCase("ravi@payledger.in")).thenReturn(Optional.of(user));
        when(walletRepository.findUserWalletAccountId(7L)).thenReturn(10L);
        when(walletRepository.findRecentTransactions(10L, 7L, 50)).thenReturn(List.of());

        walletService.getRecentTransactions(
                new TestingAuthenticationToken("ravi@payledger.in", null, "ROLE_CUSTOMER"), 500);

        verify(walletRepository).findRecentTransactions(10L, 7L, 50);
    }

    @Test
    void getActiveMerchants_returnsRepositoryList() {
        MerchantPayeeDto merchant = new MerchantPayeeDto(
                "3", "AC10049", "Metro Mart", "Grocery", 150, "pl://pay/M703");
        when(walletRepository.findActiveMerchants()).thenReturn(List.of(merchant));

        assertThat(walletService.getActiveMerchants()).containsExactly(merchant);
    }

    @Test
    void processTransfer_postsMerchantPaymentWithMdrFee() {
        AppUser user = new AppUser();
        user.setId(7L);
        user.setName("Ravi Kumar");
        user.setEmail("ravi@payledger.in");
        user.setMobile("9876543288");
        user.setTierCode("BASIC");
        user.setKycStatus("NOT_STARTED");
        user.setStatus("ACTIVE");
        user.setPinHash(new BCryptPasswordEncoder().encode("4829"));

        TestingAuthenticationToken auth = new TestingAuthenticationToken("ravi@payledger.in", null, "ROLE_CUSTOMER");
        UUID idemKey = UUID.fromString("11111111-1111-1111-1111-111111111111");

        when(appUserRepository.findByEmailIgnoreCase("ravi@payledger.in")).thenReturn(Optional.of(user));
        when(walletRepository.findIdempotencyResponse("MERCHANT_TRANSFER:7", idemKey)).thenReturn(Optional.empty());
        when(walletRepository.findActiveMerchantById(3L))
                .thenReturn(Optional.of(new MerchantAccountRow(3L, "Metro Mart", 150, 49L, "AC10049")));
        when(walletRepository.findUserWalletSnapshot(7L))
                .thenReturn(
                        new AccountSnapshotRow(10L, "AC10007", "ACTIVE", 200_000L, "2026-12-04T10:00:00Z"),
                        new AccountSnapshotRow(10L, "AC10007", "ACTIVE", 100_000L, "2026-12-04T10:00:01Z")
                );
        when(walletRepository.findTierByCode("BASIC"))
                .thenReturn(new TierRow("BASIC", "Basic (min KYC)", 1_000_000L, 1_000_000L, 0L, 10, false));
        when(walletRepository.sumActiveHolds(10L)).thenReturn(0L);
        when(walletRepository.sumMonthlyCapturedTopups(7L)).thenReturn(200_000L);
        when(walletRepository.sumP2pSentToday(10L)).thenReturn(0L);
        when(walletRepository.countTransfersToday(10L)).thenReturn(0, 1);
        when(walletRepository.findUserWalletAccountId(7L)).thenReturn(10L);
        when(walletRepository.findPlatformFeeAccountId()).thenReturn(5L);
        when(walletRepository.executeMerchantTransfer(
                10L, 49L, 5L, 100_000L, 1_500L, idemKey, 7L, null))
                .thenReturn(new TransferPostResult(1L, 90000001L, 10L, 200001L, "2026-12-04T10:00:01Z"));
        when(ledgerService.getJournal("JE-200001", auth))
                .thenReturn(new JournalEntrySummaryDto("JE-200001", "MERCHANT_PAYMENT", "1", "2026-12-04T10:00:01Z", null, List.of()));

        PayMerchantResponse res = walletService.processTransfer(
                new TransferRequest("3", null, 100_000L, null, "MERCHANT", "4829"),
                idemKey.toString(),
                auth
        );

        assertThat(res.summary().availableBalancePaise()).isEqualTo(100_000L);
        assertThat(res.transaction().id()).isEqualTo("TXN90000001");
        assertThat(res.transaction().feePaise()).isEqualTo(1_500L);
        assertThat(res.transaction().counterpartyName()).isEqualTo("Metro Mart");
        verify(walletRepository).saveIdempotencyResponse(
                eq("MERCHANT_TRANSFER:7"), eq(idemKey), eq("POST /api/v1/transfers"), anyString(), eq(200), anyString());
    }

    @Test
    void processTransfer_throwsUnprocessableEntity_whenInsufficientBalance() {
        AppUser user = new AppUser();
        user.setId(7L);
        user.setName("Ravi Kumar");
        user.setEmail("ravi@payledger.in");
        user.setMobile("9876543288");
        user.setTierCode("BASIC");
        user.setKycStatus("NOT_STARTED");
        user.setStatus("ACTIVE");
        user.setPinHash(new BCryptPasswordEncoder().encode("4829"));

        TestingAuthenticationToken auth = new TestingAuthenticationToken("ravi@payledger.in", null, "ROLE_CUSTOMER");
        when(appUserRepository.findByEmailIgnoreCase("ravi@payledger.in")).thenReturn(Optional.of(user));
        when(walletRepository.findIdempotencyResponse(eq("MERCHANT_TRANSFER:7"), any())).thenReturn(Optional.empty());
        when(walletRepository.findActiveMerchantById(3L))
                .thenReturn(Optional.of(new MerchantAccountRow(3L, "Metro Mart", 150, 49L, "AC10049")));
        when(walletRepository.findUserWalletSnapshot(7L))
                .thenReturn(new AccountSnapshotRow(10L, "AC10007", "ACTIVE", 5_000L, "2026-12-04T10:00:00Z"));
        when(walletRepository.findTierByCode("BASIC"))
                .thenReturn(new TierRow("BASIC", "Basic (min KYC)", 1_000_000L, 1_000_000L, 0L, 10, false));

        assertThatThrownBy(() -> walletService.processTransfer(
                new TransferRequest("3", null, 100_000L, null, "MERCHANT", "4829"),
                UUID.randomUUID().toString(),
                auth))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode())
                        .isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY));
    }

    @Test
    void processTransfer_rejectsIncorrectPin() {
        AppUser user = new AppUser();
        user.setId(7L);
        user.setName("Ravi Kumar");
        user.setEmail("ravi@payledger.in");
        user.setStatus("ACTIVE");
        user.setPinHash(new BCryptPasswordEncoder().encode("4829"));

        TestingAuthenticationToken auth = new TestingAuthenticationToken("ravi@payledger.in", null, "ROLE_CUSTOMER");
        when(appUserRepository.findByEmailIgnoreCase("ravi@payledger.in")).thenReturn(Optional.of(user));

        assertThatThrownBy(() -> walletService.processTransfer(
                new TransferRequest("3", null, 100_000L, null, "MERCHANT", "9999"),
                UUID.randomUUID().toString(),
                auth))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode())
                        .isEqualTo(HttpStatus.BAD_REQUEST));
    }

    @Test
    void processTransfer_p2pRejectsWhenKycNotApproved() {
        AppUser sender = new AppUser();
        sender.setId(7L);
        sender.setName("Ravi Kumar");
        sender.setEmail("ravi@payledger.in");
        sender.setMobile("9876543288");
        sender.setTierCode("BASIC");
        sender.setKycStatus("NOT_STARTED");
        sender.setStatus("ACTIVE");

        TestingAuthenticationToken auth = new TestingAuthenticationToken("ravi@payledger.in", null, "ROLE_CUSTOMER");
        when(appUserRepository.findByEmailIgnoreCase("ravi@payledger.in")).thenReturn(Optional.of(sender));
        when(walletRepository.findIdempotencyResponse(eq("P2P_TRANSFER:7"), any())).thenReturn(Optional.empty());
        when(walletRepository.findUserWalletSnapshot(7L))
                .thenReturn(new AccountSnapshotRow(10L, "AC10007", "ACTIVE", 200_000L, "2026-12-08T10:00:00Z"));
        when(walletRepository.findTierByCode("BASIC"))
                .thenReturn(new TierRow("BASIC", "Basic (min KYC)", 1_000_000L, 1_000_000L, 0L, 10, false));

        assertThatThrownBy(() -> walletService.processTransfer(
                new TransferRequest(null, "8", 50_000L, "Lunch", "P2P", null),
                UUID.randomUUID().toString(),
                auth))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode())
                        .isEqualTo(HttpStatus.FORBIDDEN));
    }

    @Test
    void processTransfer_p2pPostsZeroFeeTransferWhenFullKyc() {
        AppUser sender = new AppUser();
        sender.setId(7L);
        sender.setName("Ravi Kumar");
        sender.setEmail("ravi@payledger.in");
        sender.setMobile("9876543288");
        sender.setTierCode("FULL");
        sender.setKycStatus("APPROVED");
        sender.setStatus("ACTIVE");

        AppUser recipient = new AppUser();
        recipient.setId(8L);
        recipient.setName("Vignesh");
        recipient.setEmail("vignesh@payledger.in");
        recipient.setStatus("ACTIVE");

        TestingAuthenticationToken auth = new TestingAuthenticationToken("ravi@payledger.in", null, "ROLE_CUSTOMER");
        UUID idemKey = UUID.fromString("22222222-2222-2222-2222-222222222222");

        when(appUserRepository.findByEmailIgnoreCase("ravi@payledger.in")).thenReturn(Optional.of(sender));
        when(appUserRepository.findById(8L)).thenReturn(Optional.of(recipient));
        when(walletRepository.findIdempotencyResponse("P2P_TRANSFER:7", idemKey)).thenReturn(Optional.empty());
        when(walletRepository.findUserWalletSnapshot(7L))
                .thenReturn(
                        new AccountSnapshotRow(10L, "AC10007", "ACTIVE", 200_000L, "2026-12-08T10:00:00Z"),
                        new AccountSnapshotRow(10L, "AC10007", "ACTIVE", 150_000L, "2026-12-08T10:00:01Z")
                );
        when(walletRepository.findTierByCode("FULL"))
                .thenReturn(new TierRow("FULL", "Full KYC", 10_000_000L, 10_000_000L, 5_000_000L, 50, true));
        when(walletRepository.sumActiveHolds(10L)).thenReturn(0L);
        when(walletRepository.sumMonthlyCapturedTopups(7L)).thenReturn(200_000L);
        when(walletRepository.sumP2pSentToday(10L)).thenReturn(0L, 50_000L);
        when(walletRepository.countTransfersToday(10L)).thenReturn(0, 1);
        when(walletRepository.findUserWalletAccountId(7L)).thenReturn(10L);
        when(walletRepository.findUserWalletAccountId(8L)).thenReturn(11L);
        when(walletRepository.executeP2pTransfer(10L, 11L, 50_000L, idemKey, 7L, "Lunch"))
                .thenReturn(new TransferPostResult(2L, 90000002L, 12L, 200002L, "2026-12-08T10:00:01Z"));
        when(ledgerService.getJournal("JE-200002", auth))
                .thenReturn(new JournalEntrySummaryDto("JE-200002", "P2P_TRANSFER", "2", "2026-12-08T10:00:01Z", null, List.of()));

        PayMerchantResponse res = walletService.processTransfer(
                new TransferRequest(null, "8", 50_000L, "Lunch", "P2P", null),
                idemKey.toString(),
                auth
        );

        assertThat(res.summary().availableBalancePaise()).isEqualTo(150_000L);
        assertThat(res.transaction().id()).isEqualTo("TXN90000002");
        assertThat(res.transaction().type()).isEqualTo("P2P");
        assertThat(res.transaction().feePaise()).isZero();
        assertThat(res.transaction().counterpartyName()).isEqualTo("Vignesh");
        assertThat(res.isIdempotentReplay()).isFalse();
        verify(ledgerService).ensureUserWalletAccount(8L, "Vignesh");
    }
}
