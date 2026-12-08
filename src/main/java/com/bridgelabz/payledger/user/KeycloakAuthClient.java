package com.bridgelabz.payledger.user;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;

import java.net.URI;
import java.util.List;
import java.util.Map;

/**
 * Talks to Keycloak's Admin REST API and OIDC Token endpoint for the {@code payledger-customers} realm.
 */
@Component
public class KeycloakAuthClient {

    private static final String CUSTOMER_REALM = "payledger-customers";
    private static final String OPS_REALM = "payledger-ops";
    private static final String OPS_CLIENT_ID = "payledger-ops-app";
    private static final ParameterizedTypeReference<Map<String, Object>> MAP_TYPE =
            new ParameterizedTypeReference<>() {};

    public record TokenResult(
            String accessToken,
            String refreshToken,
            String tokenType,
            long expiresIn
    ) {
    }

    private final RestClient restClient;
    private final String keycloakBaseUrl;
    private final String customerClientId;
    private final String adminUsername;
    private final String adminPassword;

    public KeycloakAuthClient(
            @Value("${payledger.security.keycloak.base-url:http://localhost:8180}") String keycloakBaseUrl,
            @Value("${payledger.security.keycloak.customer-client-id:payledger-customer-app}") String customerClientId,
            @Value("${payledger.security.keycloak.admin-username:admin}") String adminUsername,
            @Value("${payledger.security.keycloak.admin-password:admin}") String adminPassword) {
        this.keycloakBaseUrl = keycloakBaseUrl;
        this.customerClientId = customerClientId;
        this.adminUsername = adminUsername;
        this.adminPassword = adminPassword;
        this.restClient = RestClient.builder().baseUrl(keycloakBaseUrl).build();
    }

    /**
     * Creates a new user in Keycloak ({@code payledger-customers} realm) and assigns their realm role.
     *
     * @return the Keycloak user UUID ({@code sub})
     */
    public String registerUser(String name, String email, String mobile, String password, String roleName) {
        String[] nameParts = splitName(name);
        return registerUser(email, nameParts[0], nameParts[1], email, mobile, password, roleName);
    }

    /**
     * Creates a new user in Keycloak ({@code payledger-customers} realm) with explicit username and name parts.
     */
    public String registerUser(
            String username,
            String firstName,
            String lastName,
            String email,
            String mobile,
            String password,
            String roleName) {
        String adminToken = fetchAdminToken();

        Map<String, Object> userPayload = Map.of(
                "username", username,
                "email", email,
                "firstName", firstName,
                "lastName", lastName,
                "enabled", true,
                "emailVerified", true,
                "attributes", Map.of("mobile", List.of(mobile)),
                "credentials", List.of(Map.of(
                        "type", "password",
                        "value", password,
                        "temporary", false
                ))
        );

        String keycloakUserId;
        try {
            ResponseEntity<Void> response = restClient.post()
                    .uri("/admin/realms/{realm}/users", CUSTOMER_REALM)
                    .header("Authorization", "Bearer " + adminToken)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(userPayload)
                    .retrieve()
                    .toBodilessEntity();

            URI location = response.getHeaders().getLocation();
            if (location == null) {
                throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR,
                        "Keycloak created user without Location header");
            }
            String path = location.getPath();
            keycloakUserId = path.substring(path.lastIndexOf('/') + 1);
        } catch (HttpClientErrorException.Conflict e) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "An account with this email already exists.");
        } catch (HttpClientErrorException.BadRequest e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Password does not meet security policy (min 8 chars, 1 uppercase, 1 digit, 1 special char).");
        }

        assignRealmRole(adminToken, keycloakUserId, roleName);
        return keycloakUserId;
    }

    /**
     * Deletes a Keycloak user (used as compensation if local database persistence fails).
     */
    public void deleteUserQuietly(String keycloakUserId) {
        try {
            String adminToken = fetchAdminToken();
            restClient.delete()
                    .uri("/admin/realms/{realm}/users/{id}", CUSTOMER_REALM, keycloakUserId)
                    .header("Authorization", "Bearer " + adminToken)
                    .retrieve()
                    .toBodilessEntity();
        } catch (Exception ignored) {
            // Best-effort compensation
        }
    }

    /**
     * Authenticates a customer/merchant against Keycloak's OIDC token endpoint and returns the JWT access token.
     */
    public String loginWithPassword(String email, String password) {
        return loginWithPassword(CUSTOMER_REALM, email, password).accessToken();
    }

    /**
     * Authenticates a user against the target Keycloak realm's OIDC token endpoint.
     */
    public TokenResult loginWithPassword(String realm, String username, String password) {
        String targetRealm = OPS_REALM.equalsIgnoreCase(realm) || "staff".equalsIgnoreCase(realm)
                ? OPS_REALM
                : CUSTOMER_REALM;
        String clientId = OPS_REALM.equals(targetRealm) ? OPS_CLIENT_ID : customerClientId;

        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("grant_type", "password");
        form.add("client_id", clientId);
        form.add("username", username);
        form.add("password", password);

        try {
            Map<String, Object> tokenResponse = restClient.post()
                    .uri("/realms/{realm}/protocol/openid-connect/token", targetRealm)
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .body(form)
                    .retrieve()
                    .body(MAP_TYPE);

            if (tokenResponse == null || !tokenResponse.containsKey("access_token")) {
                throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid username or password.");
            }
            String accessToken = String.valueOf(tokenResponse.get("access_token"));
            String refreshToken = tokenResponse.get("refresh_token") != null
                    ? String.valueOf(tokenResponse.get("refresh_token"))
                    : null;
            String tokenType = tokenResponse.get("token_type") != null
                    ? String.valueOf(tokenResponse.get("token_type"))
                    : "Bearer";
            long expiresIn = tokenResponse.get("expires_in") instanceof Number n ? n.longValue() : 900L;
            return new TokenResult(accessToken, refreshToken, tokenType, expiresIn);
        } catch (HttpClientErrorException.Unauthorized | HttpClientErrorException.BadRequest e) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid username or password.");
        }
    }

    private void assignRealmRole(String adminToken, String keycloakUserId, String roleName) {
        Map<String, Object> roleRep = restClient.get()
                .uri("/admin/realms/{realm}/roles/{role}", CUSTOMER_REALM, roleName)
                .header("Authorization", "Bearer " + adminToken)
                .retrieve()
                .body(MAP_TYPE);

        if (roleRep == null) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR,
                    "Role '" + roleName + "' not found in Keycloak realm");
        }

        restClient.post()
                .uri("/admin/realms/{realm}/users/{id}/role-mappings/realm", CUSTOMER_REALM, keycloakUserId)
                .header("Authorization", "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .body(List.of(roleRep))
                .retrieve()
                .toBodilessEntity();
    }

    private String fetchAdminToken() {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("grant_type", "password");
        form.add("client_id", "admin-cli");
        form.add("username", adminUsername);
        form.add("password", adminPassword);

        Map<String, Object> response = restClient.post()
                .uri("/realms/master/protocol/openid-connect/token")
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .body(form)
                .retrieve()
                .body(MAP_TYPE);

        if (response == null || !response.containsKey("access_token")) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
                    "Unable to authenticate with Keycloak admin API at " + keycloakBaseUrl);
        }
        return String.valueOf(response.get("access_token"));
    }

    private String[] splitName(String fullName) {
        String trimmed = fullName.trim();
        int space = trimmed.indexOf(' ');
        if (space < 0) {
            return new String[]{trimmed, "-"};
        }
        return new String[]{trimmed.substring(0, space), trimmed.substring(space + 1).trim()};
    }
}
