package com.bridgelabz.payledger.service;

import com.bridgelabz.payledger.security.KeycloakSecurityProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * Synchronizes pre-existing Keycloak realm users into {@code payledger.app_user}
 * on application startup so PostgreSQL always holds a complete user directory.
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "app.security.keycloak.sync-on-startup", havingValue = "true", matchIfMissing = true)
public class KeycloakUserSyncRunner implements ApplicationRunner {

    private final AuthService authService;
    private final MerchantDirectoryService merchantDirectoryService;
    private final KeycloakSecurityProperties properties;

    public KeycloakUserSyncRunner(
            AuthService authService,
            MerchantDirectoryService merchantDirectoryService,
            KeycloakSecurityProperties properties
    ) {
        this.authService = authService;
        this.merchantDirectoryService = merchantDirectoryService;
        this.properties = properties;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!StringUtils.hasText(properties.admin().clientSecret())) {
            log.warn("Skipping Keycloak user sync on startup: KEYCLOAK_ADMIN_CLIENT_SECRET is not configured");
            return;
        }
        try {
            int count = authService.syncAllKeycloakUsers();
            merchantDirectoryService.ensureMerchantsForActiveMerchantUsers();
            log.info("Synchronized {} Keycloak user(s) into payledger.app_user", count);
        } catch (Exception ex) {
            log.warn("Could not synchronize Keycloak users on startup: {}", ex.getMessage());
        }
    }
}
