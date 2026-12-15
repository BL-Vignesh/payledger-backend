package com.bridgelabz.payledger.controller;

import com.bridgelabz.payledger.dto.DisableUserRequest;
import com.bridgelabz.payledger.dto.UserStatusResponse;
import com.bridgelabz.payledger.security.CurrentUser;
import com.bridgelabz.payledger.security.KeycloakSecurityProperties;
import com.bridgelabz.payledger.service.UserService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Administrative HTTP endpoints for user lifecycle management.
 * Restricted to {@code PLATFORM_ADMIN}.
 */
@RestController
@RequestMapping("/api/v1/admin/users")
@Tag(name = "Admin Users", description = "Administrative user management endpoints (requires PLATFORM_ADMIN)")
@SecurityRequirement(name = "bearerAuth")
public class UserController {

    private final UserService userService;
    private final KeycloakSecurityProperties securityProperties;
    private final ObjectMapper objectMapper;
    private final Validator validator;

    public UserController(
            UserService userService,
            KeycloakSecurityProperties securityProperties,
            ObjectMapper objectMapper,
            Validator validator
    ) {
        this.userService = userService;
        this.securityProperties = securityProperties;
        this.objectMapper = objectMapper;
        this.validator = validator;
    }

    @Operation(
            summary = "Disable user",
            description = "Disables a user in Keycloak and updates status to FROZEN (default) or CLOSED in PostgreSQL. Accepts numeric app_user ID, Keycloak user UUID, or username.",
            requestBody = @io.swagger.v3.oas.annotations.parameters.RequestBody(
                    required = false,
                    content = @Content(schema = @Schema(implementation = DisableUserRequest.class))
            )
    )
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "User disabled and status updated"),
            @ApiResponse(responseCode = "400", description = "Invalid status or request body", content = @Content),
            @ApiResponse(responseCode = "401", description = "Missing or invalid Bearer access token", content = @Content),
            @ApiResponse(responseCode = "403", description = "Caller lacks PLATFORM_ADMIN role", content = @Content),
            @ApiResponse(responseCode = "404", description = "User not found", content = @Content)
    })
    @PostMapping("/{id}/disable")
    public ResponseEntity<UserStatusResponse> disableUser(
            @Parameter(description = "Numeric app_user ID, Keycloak user UUID, or username", example = "customer_test")
            @PathVariable String id,
            HttpServletRequest httpRequest,
            Authentication authentication
    ) throws IOException {
        DisableUserRequest body = parseOptionalRequest(httpRequest);
        CurrentUser actor = CurrentUser.from(authentication, securityProperties);
        return ResponseEntity.ok(userService.disableUser(id, body, actor.subject()));
    }

    private DisableUserRequest parseOptionalRequest(HttpServletRequest httpRequest) throws IOException {
        byte[] raw = httpRequest.getInputStream().readAllBytes();
        String json = new String(raw, StandardCharsets.UTF_8).trim();
        if (json.isEmpty()) {
            return null;
        }
        DisableUserRequest dto = objectMapper.readValue(json, DisableUserRequest.class);
        Set<ConstraintViolation<DisableUserRequest>> violations = validator.validate(dto);
        if (!violations.isEmpty()) {
            String message = violations.stream()
                    .map(ConstraintViolation::getMessage)
                    .collect(Collectors.joining("; "));
            throw new IllegalArgumentException(message);
        }
        return dto;
    }
}
