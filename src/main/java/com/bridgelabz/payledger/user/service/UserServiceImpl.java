package com.bridgelabz.payledger.user.service;

import com.bridgelabz.payledger.ledger.service.LedgerService;
import com.bridgelabz.payledger.user.AppUser;
import com.bridgelabz.payledger.user.AppUserRepository;
import com.bridgelabz.payledger.user.AuthDtos.AuthResponse;
import com.bridgelabz.payledger.user.AuthDtos.AuthUserDto;
import com.bridgelabz.payledger.user.AuthDtos.LoginRequest;
import com.bridgelabz.payledger.user.AuthDtos.RegisterRequest;
import com.bridgelabz.payledger.user.AuthDtos.RegisterResponse;
import com.bridgelabz.payledger.user.AuthDtos.SigninRequest;
import com.bridgelabz.payledger.user.AuthDtos.SigninResponse;
import com.bridgelabz.payledger.user.AuthDtos.SignupRequest;
import com.bridgelabz.payledger.user.AuthDtos.SignupResponse;
import com.bridgelabz.payledger.user.KeycloakAuthClient;
import com.bridgelabz.payledger.user.KeycloakAuthClient.TokenResult;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.Locale;

/**
 * {@link UserService} implementation backed by Keycloak (credentials & roles)
 * and PostgreSQL ({@code payledger.app_user} wallet profile).
 */
@Service
public class UserServiceImpl implements UserService {

    private final AppUserRepository appUserRepository;
    private final KeycloakAuthClient keycloakAuthClient;
    private final LedgerService ledgerService;

    public UserServiceImpl(
            AppUserRepository appUserRepository,
            KeycloakAuthClient keycloakAuthClient,
            LedgerService ledgerService) {
        this.appUserRepository = appUserRepository;
        this.keycloakAuthClient = keycloakAuthClient;
        this.ledgerService = ledgerService;
    }

    @Override
    @Transactional
    public RegisterResponse register(RegisterRequest request) {
        String email = request.email().trim().toLowerCase(Locale.ROOT);
        String mobile = request.mobile().trim();
        String name = request.name().trim();
        String role = normalizeCustomerRole(request.role());

        if (appUserRepository.existsByEmailIgnoreCase(email)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "An account with this email already exists.");
        }
        if (appUserRepository.existsByMobile(mobile)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "An account with this mobile number already exists.");
        }

        // 1. Create identity + credentials + role in Keycloak first
        String keycloakUserId = keycloakAuthClient.registerUser(
                name, email, mobile, request.password(), role);

        // 2. Persist wallet profile in PostgreSQL (compensate Keycloak if DB insert fails)
        AppUser savedUser;
        try {
            AppUser user = new AppUser();
            user.setName(name);
            user.setEmail(email);
            user.setMobile(mobile);
            savedUser = appUserRepository.save(user);
            ledgerService.ensureUserWalletAccount(savedUser.getId(), savedUser.getName());
        } catch (RuntimeException ex) {
            keycloakAuthClient.deleteUserQuietly(keycloakUserId);
            throw ex;
        }

        return new RegisterResponse(
                new AuthUserDto(String.valueOf(savedUser.getId()), savedUser.getName(), savedUser.getEmail(), role),
                "Account registered successfully. Please sign in."
        );
    }

    @Override
    @Transactional(readOnly = true)
    public AuthResponse login(LoginRequest request) {
        String email = request.email().trim().toLowerCase(Locale.ROOT);

        // 1. Verify password with Keycloak and obtain signed JWT access token
        String jwtToken = keycloakAuthClient.loginWithPassword(email, request.password());

        // 2. Load local wallet profile from PostgreSQL
        AppUser user = appUserRepository.findByEmailIgnoreCase(email)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED,
                        "User profile not found in PayLedger database."));

        if (!"ACTIVE".equals(user.getStatus())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "Account is " + user.getStatus().toLowerCase(Locale.ROOT) + ".");
        }

        return new AuthResponse(
                new AuthUserDto(String.valueOf(user.getId()), user.getName(), user.getEmail(), "CUSTOMER"),
                jwtToken
        );
    }

    @Override
    @Transactional
    public SignupResponse signup(SignupRequest request) {
        String username = request.username().trim();
        String email = request.email().trim().toLowerCase(Locale.ROOT);
        String mobile = request.mobile().trim();
        String firstName = request.firstName().trim();
        String lastName = request.lastName().trim();
        String fullName = (firstName + " " + lastName).trim();
        String role = normalizeCustomerRole(request.role());

        if (appUserRepository.existsByEmailIgnoreCase(email)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "An account with this email already exists.");
        }
        if (appUserRepository.existsByMobile(mobile)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "An account with this mobile number already exists.");
        }

        String keycloakUserId = keycloakAuthClient.registerUser(
                username, firstName, lastName, email, mobile, request.password(), role);

        AppUser savedUser = persistAppUserWithCompensation(fullName, email, mobile, keycloakUserId);

        return new SignupResponse(
                savedUser.getId(),
                keycloakUserId,
                username,
                savedUser.getName(),
                savedUser.getEmail(),
                savedUser.getMobile(),
                savedUser.getTierCode(),
                savedUser.getKycStatus(),
                savedUser.getStatus(),
                "payledger-customers",
                role
        );
    }

    @Override
    @Transactional(readOnly = true)
    public SigninResponse signin(SigninRequest request) {
        String username = request.username().trim();
        boolean isStaff = "staff".equalsIgnoreCase(request.realm())
                || "payledger-ops".equalsIgnoreCase(request.realm());
        String keycloakRealm = isStaff ? "payledger-ops" : "payledger-customers";

        TokenResult tokens = keycloakAuthClient.loginWithPassword(keycloakRealm, username, request.password());

        if (!isStaff && username.contains("@")) {
            appUserRepository.findByEmailIgnoreCase(username).ifPresent(user -> {
                if (!"ACTIVE".equals(user.getStatus())) {
                    throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                            "Account is " + user.getStatus().toLowerCase(Locale.ROOT) + ".");
                }
            });
        }

        return new SigninResponse(
                tokens.accessToken(),
                tokens.refreshToken(),
                tokens.tokenType(),
                tokens.expiresIn(),
                isStaff ? "staff" : "customer",
                username
        );
    }

    private AppUser persistAppUserWithCompensation(
            String name, String email, String mobile, String keycloakUserId) {
        try {
            AppUser user = new AppUser();
            user.setName(name);
            user.setEmail(email);
            user.setMobile(mobile);
            AppUser savedUser = appUserRepository.save(user);
            ledgerService.ensureUserWalletAccount(savedUser.getId(), savedUser.getName());
            return savedUser;
        } catch (RuntimeException ex) {
            keycloakAuthClient.deleteUserQuietly(keycloakUserId);
            throw ex;
        }
    }

    private String normalizeCustomerRole(String requestedRole) {
        if (requestedRole == null || requestedRole.isBlank() || "CUSTOMER".equalsIgnoreCase(requestedRole)) {
            return "CUSTOMER";
        }
        if ("MERCHANT".equalsIgnoreCase(requestedRole)) {
            return "MERCHANT";
        }
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                "Self-registration only supports CUSTOMER or MERCHANT roles.");
    }
}
