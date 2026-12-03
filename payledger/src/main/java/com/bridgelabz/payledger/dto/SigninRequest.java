package com.bridgelabz.payledger.dto;

import com.fasterxml.jackson.annotation.JsonIgnore;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import org.springframework.util.StringUtils;

/**
 * Request payload for Keycloak-backed user authentication ({@code POST /api/v1/auth/signin}).
 * Callers may authenticate using either {@code username} (which can be a username or email) or {@code email}.
 */
public record SigninRequest(
        @Schema(description = "Username or email address", example = "customer_test")
        String username,

        @Schema(description = "Optional email address when signing in with email instead of username", example = "customer_test@payledger.local")
        String email,

        @NotBlank(message = "Password is required")
        @Schema(description = "User password", example = "Customer@123")
        String password,

        @Pattern(
                regexp = "^(customer|staff|payledger-customer|payledger-staff)?$",
                flags = Pattern.Flag.CASE_INSENSITIVE,
                message = "Realm must be customer or staff"
        )
        @Schema(description = "Target realm selector (customer or staff)", example = "customer")
        String realm
) {

    @AssertTrue(message = "Username or email is required")
    @JsonIgnore
    @Schema(hidden = true)
    public boolean isLoginIdentifierPresent() {
        return StringUtils.hasText(username) || StringUtils.hasText(email);
    }

    @JsonIgnore
    public String loginIdentifier() {
        return StringUtils.hasText(username) ? username.trim() : email.trim();
    }
}
