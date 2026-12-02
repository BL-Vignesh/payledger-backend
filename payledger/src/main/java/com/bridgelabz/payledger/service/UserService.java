package com.bridgelabz.payledger.service;

import com.bridgelabz.payledger.dto.DisableUserRequest;
import com.bridgelabz.payledger.dto.UserStatusResponse;
import com.bridgelabz.payledger.entity.AppUser;
import com.bridgelabz.payledger.exception.UserNotFoundException;
import com.bridgelabz.payledger.repository.AppUserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.Optional;

/**
 * Business logic and transaction boundary for administrative user lifecycle actions
 * (disabling a user across Keycloak and {@code payledger.app_user}).
 */
@Service
public class UserService {

    private final AppUserRepository appUserRepository;
    private final KeycloakAdminService keycloakAdminService;

    public UserService(AppUserRepository appUserRepository, KeycloakAdminService keycloakAdminService) {
        this.appUserRepository = appUserRepository;
        this.keycloakAdminService = keycloakAdminService;
    }

    /**
     * Disables a user in Keycloak (revoking active sessions) and marks their
     * {@code payledger.app_user} status as {@code FROZEN} (default) or {@code CLOSED}.
     * Supports lookup by numeric {@code app_user.id}, {@code keycloak_user_id} UUID, or username.
     */
    @Transactional
    public UserStatusResponse disableUser(String userIdentifier, DisableUserRequest request, String actorKeycloakId) {
        AppUser user = findUser(userIdentifier)
                .orElseThrow(() -> new UserNotFoundException("User not found: " + userIdentifier));
        if (StringUtils.hasText(actorKeycloakId) && actorKeycloakId.equals(user.getKeycloakUserId())) {
            throw new IllegalArgumentException("Cannot disable your own account");
        }

        String targetStatus = resolveDisabledStatus(request);

        if (StringUtils.hasText(user.getKeycloakUserId())) {
            keycloakAdminService.setUserEnabled(user.getRealmName(), user.getKeycloakUserId(), false);
        }

        user.setStatus(targetStatus);
        AppUser saved = appUserRepository.save(user);

        return new UserStatusResponse(
                saved.getId(),
                saved.getKeycloakUserId(),
                saved.getUsername(),
                saved.getRealmName(),
                saved.getRole(),
                saved.getStatus(),
                false,
                saved.getUpdatedAt(),
                "User disabled in Keycloak and marked " + targetStatus + " in PostgreSQL"
        );
    }

    private Optional<AppUser> findUser(String rawIdentifier) {
        if (!StringUtils.hasText(rawIdentifier)) {
            throw new IllegalArgumentException("User identifier is required");
        }
        String identifier = rawIdentifier.trim();
        if (identifier.matches("^\\d+$")) {
            try {
                return appUserRepository.findById(Long.parseLong(identifier));
            } catch (NumberFormatException ignored) {
                // Fall through to Keycloak ID / username lookup for oversized numeric strings.
            }
        }
        return appUserRepository.findByKeycloakUserId(identifier)
                .or(() -> appUserRepository.findByUsernameIgnoreCase(identifier));
    }

    private static String resolveDisabledStatus(DisableUserRequest request) {
        if (request == null || !StringUtils.hasText(request.status())) {
            return "FROZEN";
        }
        String normalized = request.status().trim().toUpperCase();
        if (!"FROZEN".equals(normalized) && !"CLOSED".equals(normalized)) {
            throw new IllegalArgumentException("Disabled status must be FROZEN or CLOSED");
        }
        return normalized;
    }
}
