package com.bridgelabz.payledger.controller;

import com.bridgelabz.payledger.dto.SigninRequest;
import com.bridgelabz.payledger.dto.SigninResponse;
import com.bridgelabz.payledger.dto.SignupRequest;
import com.bridgelabz.payledger.dto.SignupResponse;
import com.bridgelabz.payledger.service.AuthService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * HTTP entry point for PayLedger authentication endpoints ({@code signup} and {@code signin}).
 */
@RestController
@RequestMapping("/api/v1/auth")
@Tag(name = "Authentication", description = "Public Keycloak signup and signin endpoints")
public class AuthController {

    private final AuthService authService;

    public AuthController(AuthService authService) {
        this.authService = authService;
    }

    @Operation(summary = "Register customer or merchant", description = "Creates a new user in Keycloak customer realm and synchronizes the profile to payledger.app_user.")
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "User created successfully"),
            @ApiResponse(responseCode = "400", description = "Validation error"),
            @ApiResponse(responseCode = "409", description = "Duplicate username, email, or mobile")
    })
    @PostMapping("/signup")
    public ResponseEntity<SignupResponse> signup(@Valid @RequestBody SignupRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(authService.signup(request));
    }

    @Operation(summary = "Sign in with username or email", description = "Authenticates against Keycloak customer or staff realm and returns Bearer JWT access token (expires in 2 hours).")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Signed in and Bearer token returned"),
            @ApiResponse(responseCode = "401", description = "Invalid credentials or disabled user")
    })
    @PostMapping("/signin")
    public ResponseEntity<SigninResponse> signin(@Valid @RequestBody SigninRequest request) {
        return ResponseEntity.ok(authService.signin(request));
    }
}
