package com.bridgelabz.payledger.user.service;

import com.bridgelabz.payledger.ledger.service.LedgerService;
import com.bridgelabz.payledger.user.AppUser;
import com.bridgelabz.payledger.user.AppUserRepository;
import com.bridgelabz.payledger.user.AuthDtos.AuthResponse;
import com.bridgelabz.payledger.user.AuthDtos.LoginRequest;
import com.bridgelabz.payledger.user.AuthDtos.RegisterRequest;
import com.bridgelabz.payledger.user.AuthDtos.RegisterResponse;
import com.bridgelabz.payledger.user.KeycloakAuthClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class UserServiceImplTest {

    @Mock
    private AppUserRepository appUserRepository;

    @Mock
    private KeycloakAuthClient keycloakAuthClient;

    @Mock
    private LedgerService ledgerService;

    private UserServiceImpl userService;

    @BeforeEach
    void setUp() {
        userService = new UserServiceImpl(appUserRepository, keycloakAuthClient, ledgerService);
    }

    @Test
    void register_createsKeycloakUser_savesAppUser_andProvisionsWallet() {
        RegisterRequest req = new RegisterRequest(
                "Ananya Verma", "Ananya.Verma@payledger.in", "9876543211", "Test@1234", "CUSTOMER");

        when(appUserRepository.existsByEmailIgnoreCase("ananya.verma@payledger.in")).thenReturn(false);
        when(appUserRepository.existsByMobile("9876543211")).thenReturn(false);
        when(keycloakAuthClient.registerUser("Ananya Verma", "ananya.verma@payledger.in",
                "9876543211", "Test@1234", "CUSTOMER")).thenReturn("kc-uuid-1");

        AppUser saved = new AppUser();
        saved.setId(1L);
        saved.setName("Ananya Verma");
        saved.setEmail("ananya.verma@payledger.in");
        saved.setMobile("9876543211");
        when(appUserRepository.save(any(AppUser.class))).thenReturn(saved);

        RegisterResponse res = userService.register(req);

        assertThat(res.user().id()).isEqualTo("1");
        assertThat(res.user().email()).isEqualTo("ananya.verma@payledger.in");
        assertThat(res.user().role()).isEqualTo("CUSTOMER");
        verify(ledgerService).ensureUserWalletAccount(1L, "Ananya Verma");
    }

    @Test
    void register_throwsConflict_whenEmailAlreadyExists() {
        RegisterRequest req = new RegisterRequest(
                "Ananya Verma", "ananya@payledger.in", "9876543211", "Test@1234", "CUSTOMER");
        when(appUserRepository.existsByEmailIgnoreCase("ananya@payledger.in")).thenReturn(true);

        assertThatThrownBy(() -> userService.register(req))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode())
                        .isEqualTo(HttpStatus.CONFLICT));

        verifyNoInteractions(keycloakAuthClient, ledgerService);
    }

    @Test
    void register_compensatesKeycloak_whenDatabaseSaveFails() {
        RegisterRequest req = new RegisterRequest(
                "Ananya Verma", "ananya@payledger.in", "9876543211", "Test@1234", "CUSTOMER");
        when(appUserRepository.existsByEmailIgnoreCase("ananya@payledger.in")).thenReturn(false);
        when(appUserRepository.existsByMobile("9876543211")).thenReturn(false);
        when(keycloakAuthClient.registerUser("Ananya Verma", "ananya@payledger.in",
                "9876543211", "Test@1234", "CUSTOMER")).thenReturn("kc-uuid-99");
        when(appUserRepository.save(any(AppUser.class))).thenThrow(new RuntimeException("DB error"));

        assertThatThrownBy(() -> userService.register(req)).isInstanceOf(RuntimeException.class);

        verify(keycloakAuthClient).deleteUserQuietly("kc-uuid-99");
    }

    @Test
    void register_rejectsStaffRoleSelfRegistration() {
        RegisterRequest req = new RegisterRequest(
                "Attacker", "bad@payledger.in", "9876543211", "Test@1234", "OPS_SUPERVISOR");

        assertThatThrownBy(() -> userService.register(req))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode())
                        .isEqualTo(HttpStatus.BAD_REQUEST));
    }

    @Test
    void login_returnsUserAndJwtToken_whenActive() {
        LoginRequest req = new LoginRequest("ananya@payledger.in", "Test@1234");
        AppUser user = new AppUser();
        user.setId(1L);
        user.setName("Ananya Verma");
        user.setEmail("ananya@payledger.in");
        user.setStatus("ACTIVE");

        when(keycloakAuthClient.loginWithPassword("ananya@payledger.in", "Test@1234"))
                .thenReturn("jwt-token-xyz");
        when(appUserRepository.findByEmailIgnoreCase("ananya@payledger.in"))
                .thenReturn(Optional.of(user));

        AuthResponse res = userService.login(req);

        assertThat(res.token()).isEqualTo("jwt-token-xyz");
        assertThat(res.user().id()).isEqualTo("1");
        assertThat(res.user().role()).isEqualTo("CUSTOMER");
    }

    @Test
    void login_throwsForbidden_whenAccountIsFrozen() {
        LoginRequest req = new LoginRequest("frozen@payledger.in", "Test@1234");
        AppUser user = new AppUser();
        user.setId(2L);
        user.setEmail("frozen@payledger.in");
        user.setStatus("FROZEN");

        when(keycloakAuthClient.loginWithPassword("frozen@payledger.in", "Test@1234"))
                .thenReturn("jwt-token");
        when(appUserRepository.findByEmailIgnoreCase("frozen@payledger.in"))
                .thenReturn(Optional.of(user));

        assertThatThrownBy(() -> userService.login(req))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode())
                        .isEqualTo(HttpStatus.FORBIDDEN));
    }
}
