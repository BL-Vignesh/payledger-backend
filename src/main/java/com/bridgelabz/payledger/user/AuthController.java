package com.bridgelabz.payledger.user;

import com.bridgelabz.payledger.user.AuthDtos.AuthResponse;
import com.bridgelabz.payledger.user.AuthDtos.LoginRequest;
import com.bridgelabz.payledger.user.AuthDtos.RegisterRequest;
import com.bridgelabz.payledger.user.AuthDtos.RegisterResponse;
import com.bridgelabz.payledger.user.AuthDtos.SigninRequest;
import com.bridgelabz.payledger.user.AuthDtos.SigninResponse;
import com.bridgelabz.payledger.user.AuthDtos.SignupRequest;
import com.bridgelabz.payledger.user.AuthDtos.SignupResponse;
import com.bridgelabz.payledger.user.service.UserService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Public authentication endpoints consumed by {@code payledger-frontend}:
 * <ul>
 *   <li>{@code POST /api/v1/auth/register}</li>
 *   <li>{@code POST /api/v1/auth/login}</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {

    private final UserService userService;

    public AuthController(UserService userService) {
        this.userService = userService;
    }

    @PostMapping("/register")
    public ResponseEntity<RegisterResponse> register(@Valid @RequestBody RegisterRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(userService.register(request));
    }

    @PostMapping("/login")
    public ResponseEntity<AuthResponse> login(@Valid @RequestBody LoginRequest request) {
        return ResponseEntity.ok(userService.login(request));
    }

    @PostMapping("/signup")
    public ResponseEntity<SignupResponse> signup(@Valid @RequestBody SignupRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(userService.signup(request));
    }

    @PostMapping("/signin")
    public ResponseEntity<SigninResponse> signin(@Valid @RequestBody SigninRequest request) {
        return ResponseEntity.ok(userService.signin(request));
    }
}
