package com.bridgelabz.payledger.service;

import com.bridgelabz.payledger.dto.PinStatusResponse;
import com.bridgelabz.payledger.dto.SetPinRequest;
import com.bridgelabz.payledger.entity.Account;
import com.bridgelabz.payledger.entity.AppUser;
import com.bridgelabz.payledger.repository.AppUserRepository;
import com.bridgelabz.payledger.security.CurrentUser;
import com.bridgelabz.payledger.security.KeycloakRealm;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AppPinServiceTest {

    @Mock
    private AppUserRepository appUserRepository;

    @Mock
    private WalletAccountService walletAccountService;

    private AppPinService appPinService;

    @BeforeEach
    void setUp() {
        appPinService = new AppPinService(appUserRepository, walletAccountService);
    }

    @Test
    void setWalletPinStoresBcryptAndRequiresCurrentPinOnRotation() {
        CurrentUser currentUser = new CurrentUser(
                "sub-1", "customer_test", "customer_test@payledger.local",
                "http://localhost:8180/realms/payledger-customer",
                KeycloakRealm.CUSTOMER, List.of("CUSTOMER"));
        AppUser user = new AppUser();
        user.setId(1L);
        user.setUsername("customer_test");
        Account wallet = new Account();
        wallet.setId(8L);

        when(walletAccountService.resolveAppUser(currentUser)).thenReturn(user);
        when(appUserRepository.saveAndFlush(any(AppUser.class))).thenAnswer(inv -> inv.getArgument(0));
        when(walletAccountService.getOrCreateUserWallet(user)).thenReturn(wallet);

        appPinService.setWalletPin(currentUser, new SetPinRequest("5678"));
        assertThat(user.getPinHash()).startsWith("$2");

        PinStatusResponse status = appPinService.getPinStatus(currentUser);
        assertThat(status.pinSet()).isTrue();

        assertThatThrownBy(() -> appPinService.setWalletPin(currentUser, new SetPinRequest("9012", "0000")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Current App PIN is incorrect");

        assertThatCode(() -> appPinService.setWalletPin(currentUser, new SetPinRequest("9012", "5678")))
                .doesNotThrowAnyException();
    }

    @Test
    void verifyTransferPinSupportsOmittedPinLegacySha256AndBcrypt() throws Exception {
        AppUser user = new AppUser();
        user.setId(1L);

        assertThatCode(() -> appPinService.verifyTransferPin(user, null)).doesNotThrowAnyException();
        assertThatCode(() -> appPinService.verifyTransferPin(user, "1234")).doesNotThrowAnyException();
        assertThatThrownBy(() -> appPinService.verifyTransferPin(user, "9999"))
                .isInstanceOf(IllegalArgumentException.class);

        byte[] digest = MessageDigest.getInstance("SHA-256").digest("4321".getBytes(StandardCharsets.UTF_8));
        user.setPinHash(HexFormat.of().formatHex(digest));
        assertThatCode(() -> appPinService.verifyTransferPin(user, "4321")).doesNotThrowAnyException();
        assertThatThrownBy(() -> appPinService.verifyTransferPin(user, "1234"))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
