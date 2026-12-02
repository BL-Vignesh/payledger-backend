package com.bridgelabz.payledger.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

/**
 * Request payload for Keycloak-backed user authentication ({@code POST /api/v1/auth/signin}).
 */
public record SigninRequest(
        @NotBlank(message = "Username is required")
        String username,

        @NotBlank(message = "Password is required")
        String password,

        @Pattern(
                regexp = "^(customer|staff|payledger-customer|payledger-staff)?$",
                flags = Pattern.Flag.CASE_INSENSITIVE,
                message = "Realm must be customer or staff"
        )
        String realm
) {
}
