package com.bridgelabz.payledger.user;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Request/response DTOs matching {@code payledger-frontend/src/features/auth/types/auth.types.ts}.
 */
public final class AuthDtos {

    private AuthDtos() {
    }

    public record RegisterRequest(
            @NotBlank(message = "Name is required")
            String name,

            @NotBlank(message = "Email is required")
            @Email(message = "Invalid email format")
            String email,

            @NotBlank(message = "Mobile number is required")
            @Pattern(regexp = "^[6-9][0-9]{9}$", message = "Mobile must be a 10-digit Indian number starting with 6-9")
            String mobile,

            @NotBlank(message = "Password is required")
            @Size(min = 8, message = "Password must be at least 8 characters")
            String password,

            String role
    ) {
    }

    public record LoginRequest(
            @NotBlank(message = "Email is required")
            @Email(message = "Invalid email format")
            String email,

            @NotBlank(message = "Password is required")
            String password
    ) {
    }

    public record AuthUserDto(
            String id,
            String name,
            String email,
            String role
    ) {
    }

    public record RegisterResponse(
            AuthUserDto user,
            String message
    ) {
    }

    public record AuthResponse(
            AuthUserDto user,
            String token
    ) {
    }

    public record SigninRequest(
            @NotBlank(message = "Username is required")
            String username,

            @NotBlank(message = "Password is required")
            String password,

            String realm
    ) {
    }

    public record SigninResponse(
            String accessToken,
            String refreshToken,
            String tokenType,
            long expiresIn,
            String realm,
            String username
    ) {
    }

    public record SignupRequest(
            @NotBlank(message = "Username is required")
            String username,

            @NotBlank(message = "Email is required")
            @Email(message = "Invalid email format")
            String email,

            @NotBlank(message = "Mobile number is required")
            @Pattern(regexp = "^[6-9][0-9]{9}$", message = "Mobile must be a 10-digit Indian number starting with 6-9")
            String mobile,

            @NotBlank(message = "First name is required")
            String firstName,

            @NotBlank(message = "Last name is required")
            String lastName,

            @NotBlank(message = "Password is required")
            @Size(min = 8, message = "Password must be at least 8 characters")
            String password,

            String role
    ) {
    }

    public record SignupResponse(
            Long id,
            String keycloakUserId,
            String username,
            String name,
            String email,
            String mobile,
            String tierCode,
            String kycStatus,
            String status,
            String realm,
            String role
    ) {
    }

    public record ApiErrorResponse(
            String message,
            int statusCode
    ) {
    }
}
