package com.bridgelabz.payledger.service;

import com.bridgelabz.payledger.dto.SigninResponse;
import com.bridgelabz.payledger.security.KeycloakSecurityProperties;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.stereotype.Service;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.util.StringUtils;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

import java.net.URI;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Backend-only integration with Keycloak Admin & Token REST APIs using the confidential
 * {@code payledger-backend-admin} client.
 * <p>
 * Never expose these credentials or direct Keycloak admin endpoints to the frontend.
 * Passwords are verified and stored strictly in Keycloak, never in PostgreSQL.
 */
@Service
public class KeycloakAdminService {

    private static final Set<String> PAYLEDGER_ROLES = Set.of(
            "CUSTOMER",
            "MERCHANT",
            "PLATFORM_ADMIN",
            "OPERATIONS_MAKER",
            "OPERATIONS_CHECKER",
            "COMPLIANCE_OFFICER",
            "FINANCE_OFFICER",
            "AUDITOR"
    );

    private final KeycloakSecurityProperties properties;
    private final RestClient restClient;

    @Autowired
    public KeycloakAdminService(KeycloakSecurityProperties properties) {
        this(properties, RestClient.builder().build());
    }

    KeycloakAdminService(KeycloakSecurityProperties properties, RestClient restClient) {
        this.properties = properties;
        this.restClient = restClient;
    }

    /**
     * Provisions a new user in the {@code payledger-customer} Keycloak realm and assigns
     * the specified realm role ({@code CUSTOMER} or {@code MERCHANT}).
     *
     * @return the newly created Keycloak user ID ({@code sub})
     */
    public String provisionCustomerRealmUser(
            String username,
            String email,
            String firstName,
            String lastName,
            char[] initialPassword,
            String realmRole
    ) {
        return provisionCustomerRealmUser(username, email, null, firstName, lastName, initialPassword, realmRole);
    }

    /**
     * Provisions a new user in {@code payledger-customer} with an optional {@code mobile}
     * attribute and assigns {@code CUSTOMER} or {@code MERCHANT}.
     */
    public String provisionCustomerRealmUser(
            String username,
            String email,
            String mobile,
            String firstName,
            String lastName,
            char[] initialPassword,
            String realmRole
    ) {
        if (!"CUSTOMER".equals(realmRole) && !"MERCHANT".equals(realmRole)) {
            throw new IllegalArgumentException("Unsupported customer realm role: " + realmRole);
        }

        String adminToken = obtainAdminAccessToken(properties.admin().customerRealm());
        String baseUrl = KeycloakSecurityProperties.normalizeIssuer(properties.admin().serverUrl());
        String realm = properties.admin().customerRealm();

        Map<String, Object> userPayload = new LinkedHashMap<>();
        userPayload.put("username", username);
        userPayload.put("email", email);
        userPayload.put("firstName", firstName);
        userPayload.put("lastName", lastName);
        userPayload.put("enabled", true);
        userPayload.put("emailVerified", true);
        if (StringUtils.hasText(mobile)) {
            userPayload.put("attributes", Map.of("mobile", List.of(mobile)));
        }
        userPayload.put("credentials", List.of(Map.of(
                "type", "password",
                "value", new String(initialPassword),
                "temporary", false
        )));

        ResponseEntity<Void> createResponse = restClient.post()
                .uri(baseUrl + "/admin/realms/{realm}/users", realm)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .body(userPayload)
                .retrieve()
                .toBodilessEntity();

        URI location = createResponse.getHeaders().getLocation();
        if (location == null) {
            throw new IllegalStateException("Keycloak did not return created user Location header");
        }
        String path = location.getPath();
        String userId = path.substring(path.lastIndexOf('/') + 1);

        Map<String, Object> roleRepresentation = restClient.get()
                .uri(baseUrl + "/admin/realms/{realm}/roles/{roleName}", realm, realmRole)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .retrieve()
                .body(new ParameterizedTypeReference<>() {
                });

        if (roleRepresentation == null) {
            throw new IllegalStateException("Keycloak realm role not found: " + realmRole);
        }

        restClient.post()
                .uri(baseUrl + "/admin/realms/{realm}/users/{userId}/role-mappings/realm", realm, userId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .body(List.of(roleRepresentation))
                .retrieve()
                .toBodilessEntity();

        return userId;
    }

    /**
     * Verifies the user exists (by username or email) and is enabled in the target Keycloak realm,
     * authenticates their credentials with Keycloak, and returns the issued OIDC token payload.
     */
    public SigninResponse authenticateUser(String usernameOrEmail, char[] password, String realmSelector) {
        String identifier = usernameOrEmail.trim();
        String realm = resolveRealmName(realmSelector);
        String baseUrl = KeycloakSecurityProperties.normalizeIssuer(properties.admin().serverUrl());
        String adminToken = obtainAdminAccessToken(realm);

        Map<String, Object> matchedUser = findKeycloakUserByUsernameOrEmail(baseUrl, adminToken, realm, identifier)
                .orElseThrow(() -> new BadCredentialsException("Invalid username or password"));

        Object enabledFlag = matchedUser.get("enabled");
        if (enabledFlag instanceof Boolean enabled && !enabled) {
            throw new BadCredentialsException("User account is disabled");
        }

        String resolvedUsername = matchedUser.get("username") instanceof String u && StringUtils.hasText(u)
                ? u
                : identifier;

        KeycloakSecurityProperties.AdminClientProperties admin = properties.admin();
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("grant_type", "password");
        form.add("client_id", admin.clientId());
        form.add("client_secret", admin.clientSecret());
        form.add("username", resolvedUsername);
        form.add("password", new String(password));
        form.add("scope", "openid profile email");

        try {
            Map<String, Object> tokenResponse = restClient.post()
                    .uri(baseUrl + "/realms/{realm}/protocol/openid-connect/token", realm)
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .body(form)
                    .retrieve()
                    .body(new ParameterizedTypeReference<>() {
                    });

            if (tokenResponse == null || !(tokenResponse.get("access_token") instanceof String accessToken)) {
                throw new BadCredentialsException("Failed to issue Keycloak token");
            }

            String refreshToken = tokenResponse.get("refresh_token") instanceof String rt ? rt : null;
            String tokenType = tokenResponse.get("token_type") instanceof String tt ? tt : "Bearer";
            long expiresIn = tokenResponse.get("expires_in") instanceof Number n ? n.longValue() : 0L;

            return new SigninResponse(accessToken, refreshToken, tokenType, expiresIn, realm, resolvedUsername);
        } catch (HttpClientErrorException.Unauthorized | HttpClientErrorException.BadRequest ex) {
            throw new BadCredentialsException("Invalid username or password", ex);
        }
    }

    private Optional<Map<String, Object>> findKeycloakUserByUsernameOrEmail(
            String baseUrl,
            String adminToken,
            String realm,
            String identifier
    ) {
        List<Map<String, Object>> byUsername = restClient.get()
                .uri(baseUrl + "/admin/realms/{realm}/users?username={username}&exact=true", realm, identifier)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .retrieve()
                .body(new ParameterizedTypeReference<>() {
                });

        if (byUsername != null && !byUsername.isEmpty()) {
            return Optional.of(byUsername.getFirst());
        }

        if (identifier.contains("@")) {
            List<Map<String, Object>> byEmail = restClient.get()
                    .uri(baseUrl + "/admin/realms/{realm}/users?email={email}&exact=true", realm, identifier.toLowerCase())
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                    .retrieve()
                    .body(new ParameterizedTypeReference<>() {
                    });

            if (byEmail != null && !byEmail.isEmpty()) {
                return Optional.of(byEmail.getFirst());
            }
        }
        return Optional.empty();
    }

    /**
     * Lists all non-service-account users and their PayLedger realm roles in the specified realm.
     */
    public List<KeycloakUserRecord> listRealmUsers(String realm) {
        String baseUrl = KeycloakSecurityProperties.normalizeIssuer(properties.admin().serverUrl());
        String adminToken = obtainAdminAccessToken(realm);

        List<Map<String, Object>> rawUsers = restClient.get()
                .uri(baseUrl + "/admin/realms/{realm}/users?max=1000", realm)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .retrieve()
                .body(new ParameterizedTypeReference<>() {
                });

        if (rawUsers == null || rawUsers.isEmpty()) {
            return List.of();
        }

        List<KeycloakUserRecord> result = new ArrayList<>();
        for (Map<String, Object> rawUser : rawUsers) {
            KeycloakUserRecord record = toUserRecord(baseUrl, adminToken, realm, rawUser);
            if (record != null) {
                result.add(record);
            }
        }
        return result;
    }

    /**
     * Fetches a single non-service-account user's details and role from Keycloak.
     */
    public Optional<KeycloakUserRecord> findRealmUser(String realm, String username) {
        String baseUrl = KeycloakSecurityProperties.normalizeIssuer(properties.admin().serverUrl());
        String adminToken = obtainAdminAccessToken(realm);

        List<Map<String, Object>> matchingUsers = restClient.get()
                .uri(baseUrl + "/admin/realms/{realm}/users?username={username}&exact=true", realm, username)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .retrieve()
                .body(new ParameterizedTypeReference<>() {
                });

        if (matchingUsers == null || matchingUsers.isEmpty()) {
            return Optional.empty();
        }
        return Optional.ofNullable(toUserRecord(baseUrl, adminToken, realm, matchingUsers.getFirst()));
    }

    /**
     * Enables or disables a user account in Keycloak and revokes active sessions when disabled.
     */
    public void setUserEnabled(String realm, String keycloakUserId, boolean enabled) {
        String baseUrl = KeycloakSecurityProperties.normalizeIssuer(properties.admin().serverUrl());
        String adminToken = obtainAdminAccessToken(realm);

        try {
            restClient.put()
                    .uri(baseUrl + "/admin/realms/{realm}/users/{userId}", realm, keycloakUserId)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("enabled", enabled))
                    .retrieve()
                    .toBodilessEntity();

            if (!enabled) {
                restClient.post()
                        .uri(baseUrl + "/admin/realms/{realm}/users/{userId}/logout", realm, keycloakUserId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .retrieve()
                        .toBodilessEntity();
            }
        } catch (HttpClientErrorException.NotFound ignored) {
            // User already absent in Keycloak; database state remains authoritative.
        }
    }

    /**
     * Updates a user's verified email address in Keycloak.
     */
    public void updateUserEmail(String realm, String keycloakUserId, String newEmail) {
        if (!StringUtils.hasText(realm) || !StringUtils.hasText(keycloakUserId) || !StringUtils.hasText(newEmail)) {
            return;
        }
        String baseUrl = KeycloakSecurityProperties.normalizeIssuer(properties.admin().serverUrl());
        String adminToken = obtainAdminAccessToken(realm);

        try {
            restClient.put()
                    .uri(baseUrl + "/admin/realms/{realm}/users/{userId}", realm, keycloakUserId)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("email", newEmail, "emailVerified", true))
                    .retrieve()
                    .toBodilessEntity();
        } catch (HttpClientErrorException.NotFound ignored) {
            // User absent in Keycloak; database state remains authoritative.
        }
    }

    private KeycloakUserRecord toUserRecord(
            String baseUrl,
            String adminToken,
            String realm,
            Map<String, Object> rawUser
    ) {
        String id = rawUser.get("id") instanceof String s ? s : null;
        String username = rawUser.get("username") instanceof String s ? s : null;
        if (!StringUtils.hasText(id) || !StringUtils.hasText(username) || username.startsWith("service-account-")) {
            return null;
        }

        String email = rawUser.get("email") instanceof String s && StringUtils.hasText(s)
                ? s.trim().toLowerCase()
                : null;
        String firstName = rawUser.get("firstName") instanceof String s ? s.trim() : "";
        String lastName = rawUser.get("lastName") instanceof String s ? s.trim() : "";
        boolean enabled = !(rawUser.get("enabled") instanceof Boolean b) || b;
        String mobile = extractMobile(rawUser);
        String role = fetchPayledgerRole(baseUrl, adminToken, realm, id);

        return new KeycloakUserRecord(id, username, email, firstName, lastName, enabled, realm, role, mobile);
    }

    private String fetchPayledgerRole(String baseUrl, String adminToken, String realm, String userId) {
        List<Map<String, Object>> roles = restClient.get()
                .uri(baseUrl + "/admin/realms/{realm}/users/{userId}/role-mappings/realm", realm, userId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .retrieve()
                .body(new ParameterizedTypeReference<>() {
                });

        if (roles != null) {
            for (Map<String, Object> roleObj : roles) {
                if (roleObj.get("name") instanceof String roleName && PAYLEDGER_ROLES.contains(roleName)) {
                    return roleName;
                }
            }
        }
        return realm.equals(properties.admin().staffRealm()) ? "STAFF" : "CUSTOMER";
    }

    private static String extractMobile(Map<String, Object> rawUser) {
        Object attributesObj = rawUser.get("attributes");
        if (!(attributesObj instanceof Map<?, ?> attributes)) {
            return null;
        }
        Object mobileObj = attributes.get("mobile");
        if (mobileObj instanceof List<?> values && !values.isEmpty() && values.getFirst() instanceof String mobile) {
            String trimmed = mobile.trim();
            if (trimmed.matches("^[6-9][0-9]{9}$")) {
                return trimmed;
            }
        }
        return null;
    }

    private String resolveRealmName(String realmSelector) {
        String normalized = StringUtils.hasText(realmSelector) ? realmSelector.trim().toLowerCase() : "customer";
        return switch (normalized) {
            case "customer", "payledger-customer" -> properties.admin().customerRealm();
            case "staff", "payledger-staff" -> StringUtils.hasText(properties.admin().staffRealm())
                    ? properties.admin().staffRealm()
                    : "payledger-staff";
            default -> throw new IllegalArgumentException("Unsupported realm: " + realmSelector);
        };
    }

    private String obtainAdminAccessToken(String realm) {
        KeycloakSecurityProperties.AdminClientProperties admin = properties.admin();
        if (!StringUtils.hasText(admin.serverUrl())
                || !StringUtils.hasText(realm)
                || !StringUtils.hasText(admin.clientId())
                || !StringUtils.hasText(admin.clientSecret())) {
            throw new IllegalStateException("Keycloak admin client properties are not configured");
        }

        String baseUrl = KeycloakSecurityProperties.normalizeIssuer(admin.serverUrl());
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("grant_type", "client_credentials");
        form.add("client_id", admin.clientId());
        form.add("client_secret", admin.clientSecret());

        Map<String, Object> tokenResponse = restClient.post()
                .uri(baseUrl + "/realms/{realm}/protocol/openid-connect/token", realm)
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .body(form)
                .retrieve()
                .body(new ParameterizedTypeReference<>() {
                });

        if (tokenResponse == null || !(tokenResponse.get("access_token") instanceof String accessToken)) {
            throw new IllegalStateException("Failed to obtain Keycloak admin access token");
        }
        return accessToken;
    }

    public record KeycloakUserRecord(
            String keycloakUserId,
            String username,
            String email,
            String firstName,
            String lastName,
            boolean enabled,
            String realmName,
            String role,
            String mobile
    ) {
    }
}
