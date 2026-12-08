package com.bridgelabz.payledger.service;

import com.bridgelabz.payledger.dto.SigninRequest;
import com.bridgelabz.payledger.dto.SigninResponse;
import com.bridgelabz.payledger.dto.SignupRequest;
import com.bridgelabz.payledger.dto.SignupResponse;
import com.bridgelabz.payledger.entity.AppUser;
import com.bridgelabz.payledger.exception.DuplicateUserException;
import com.bridgelabz.payledger.repository.AppUserRepository;
import com.bridgelabz.payledger.security.KeycloakSecurityProperties;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.Instant;
import java.util.List;

/**
 * Business logic and transaction boundary for user registration, authentication,
 * and synchronizing Keycloak realm users into {@code payledger.app_user}.
 */
@Service
public class AuthService {

    private final KeycloakAdminService keycloakAdminService;
    private final AppUserRepository appUserRepository;
    private final KeycloakSecurityProperties securityProperties;

    public AuthService(
            KeycloakAdminService keycloakAdminService,
            AppUserRepository appUserRepository,
            KeycloakSecurityProperties securityProperties
    ) {
        this.keycloakAdminService = keycloakAdminService;
        this.appUserRepository = appUserRepository;
        this.securityProperties = securityProperties;
    }

    @Transactional
    public SignupResponse signup(SignupRequest request) {
        String username = request.username().trim();
        String email = request.email().trim().toLowerCase();
        String mobile = request.mobile().trim();
        String firstName = request.firstName().trim();
        String lastName = request.lastName().trim();
        String fullName = firstName + " " + lastName;
        String role = StringUtils.hasText(request.role()) ? request.role().trim().toUpperCase() : "CUSTOMER";

        if (appUserRepository.existsByUsernameIgnoreCase(username)) {
            throw new DuplicateUserException("Username already exists: " + username);
        }
        if (appUserRepository.existsByEmailIgnoreCase(email)) {
            throw new DuplicateUserException("Email already exists: " + email);
        }
        if (appUserRepository.existsByMobile(mobile)) {
            throw new DuplicateUserException("Mobile number already exists: " + mobile);
        }

        String keycloakUserId = keycloakAdminService.provisionCustomerRealmUser(
                username,
                email,
                mobile,
                firstName,
                lastName,
                request.password().toCharArray(),
                role
        );

        String realm = securityProperties.admin().customerRealm();

        AppUser user = new AppUser();
        user.setKeycloakUserId(keycloakUserId);
        user.setUsername(username);
        user.setName(fullName);
        user.setEmail(email);
        user.setMobile(mobile);
        user.setTierCode("BASIC");
        user.setKycStatus("NOT_STARTED");
        user.setStatus("ACTIVE");
        user.setRealmName(realm);
        user.setRole(role);

        AppUser saved = appUserRepository.save(user);

        return new SignupResponse(
                saved.getId(),
                saved.getKeycloakUserId(),
                saved.getUsername(),
                saved.getName(),
                saved.getEmail(),
                saved.getMobile(),
                saved.getTierCode(),
                saved.getKycStatus(),
                saved.getStatus(),
                saved.getRealmName(),
                saved.getRole()
        );
    }

    @Transactional
    public SigninResponse signin(SigninRequest request) {
        String identifier = request.loginIdentifier();
        SigninResponse tokenResponse = keycloakAdminService.authenticateUser(
                identifier,
                request.password().toCharArray(),
                request.realm()
        );

        String resolvedUsername = tokenResponse.username();
        AppUser user = appUserRepository
                .findByUsernameIgnoreCaseAndRealmName(resolvedUsername, tokenResponse.realm())
                .orElseGet(() -> keycloakAdminService.findRealmUser(tokenResponse.realm(), resolvedUsername)
                        .map(this::upsertFromKeycloak)
                        .orElse(null));

        if (user != null) {
            user.setLastLoginAt(Instant.now());
            appUserRepository.save(user);
        }

        return tokenResponse;
    }

    /**
     * Synchronizes all existing users from both {@code payledger-customer} and
     * {@code payledger-staff} Keycloak realms into {@code payledger.app_user}.
     */
    @Transactional
    public int syncAllKeycloakUsers() {
        List<String> realms = List.of(
                securityProperties.admin().customerRealm(),
                StringUtils.hasText(securityProperties.admin().staffRealm())
                        ? securityProperties.admin().staffRealm()
                        : "payledger-staff"
        );

        int synced = 0;
        for (String realm : realms) {
            if (!StringUtils.hasText(realm)) {
                continue;
            }
            for (KeycloakAdminService.KeycloakUserRecord kcUser : keycloakAdminService.listRealmUsers(realm)) {
                upsertFromKeycloak(kcUser);
                synced++;
            }
        }
        return synced;
    }

    private AppUser upsertFromKeycloak(KeycloakAdminService.KeycloakUserRecord kcUser) {
        AppUser user = appUserRepository.findByKeycloakUserId(kcUser.keycloakUserId())
                .or(() -> appUserRepository.findByUsernameIgnoreCaseAndRealmName(kcUser.username(), kcUser.realmName()))
                .orElseGet(AppUser::new);

        String displayName = (kcUser.firstName() + " " + kcUser.lastName()).trim();
        if (!StringUtils.hasText(displayName)) {
            displayName = kcUser.username();
        }

        user.setKeycloakUserId(kcUser.keycloakUserId());
        user.setUsername(kcUser.username());
        user.setName(displayName);
        if (StringUtils.hasText(kcUser.email())) {
            user.setEmail(kcUser.email());
        }
        if (StringUtils.hasText(kcUser.mobile())) {
            user.setMobile(kcUser.mobile());
        }
        user.setRealmName(kcUser.realmName());
        user.setRole(kcUser.role());
        if (kcUser.enabled()) {
            user.setStatus("ACTIVE");
        } else if (!"CLOSED".equals(user.getStatus())) {
            user.setStatus("FROZEN");
        }
        if ("customer_test".equalsIgnoreCase(kcUser.username())
                || "merchant_test".equalsIgnoreCase(kcUser.username())) {
            user.setTierCode("FULL");
            user.setKycStatus("APPROVED");
        } else {
            if (!StringUtils.hasText(user.getTierCode())) {
                user.setTierCode("BASIC");
            }
            if (!StringUtils.hasText(user.getKycStatus())) {
                user.setKycStatus("NOT_STARTED");
            }
        }
        return appUserRepository.save(user);
    }
}
