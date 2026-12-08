package com.bridgelabz.payledger.user;

import com.bridgelabz.payledger.user.AuthDtos.AuthResponse;
import com.bridgelabz.payledger.user.AuthDtos.AuthUserDto;
import com.bridgelabz.payledger.user.AuthDtos.LoginRequest;
import com.bridgelabz.payledger.user.AuthDtos.RegisterRequest;
import com.bridgelabz.payledger.user.AuthDtos.RegisterResponse;
import com.bridgelabz.payledger.user.AuthDtos.SigninRequest;
import com.bridgelabz.payledger.user.AuthDtos.SigninResponse;
import com.bridgelabz.payledger.user.AuthDtos.SignupRequest;
import com.bridgelabz.payledger.user.AuthDtos.SignupResponse;
import com.bridgelabz.payledger.user.exception.UserGlobalExceptionHandler;
import com.bridgelabz.payledger.user.service.UserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.server.ResponseStatusException;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class AuthControllerTest {

    @Mock
    private UserService userService;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders
                .standaloneSetup(new AuthController(userService))
                .setControllerAdvice(new UserGlobalExceptionHandler())
                .build();
    }

    @Test
    void register_returns201Created_forValidPayload() throws Exception {
        when(userService.register(any(RegisterRequest.class))).thenReturn(
                new RegisterResponse(
                        new AuthUserDto("1", "Karthik Nair", "karthik@payledger.in", "CUSTOMER"),
                        "Account registered successfully. Please sign in."
                )
        );

        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "Karthik Nair",
                                  "email": "karthik@payledger.in",
                                  "mobile": "9876543212",
                                  "password": "Password@123",
                                  "role": "CUSTOMER"
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.user.id").value("1"))
                .andExpect(jsonPath("$.user.email").value("karthik@payledger.in"))
                .andExpect(jsonPath("$.message").value("Account registered successfully. Please sign in."));
    }

    @Test
    void register_returns400_forInvalidMobile() throws Exception {
        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "Karthik Nair",
                                  "email": "karthik@payledger.in",
                                  "mobile": "12345",
                                  "password": "Password@123",
                                  "role": "CUSTOMER"
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.statusCode").value(400));
    }

    @Test
    void login_returns200AndToken_forValidCredentials() throws Exception {
        when(userService.login(any(LoginRequest.class))).thenReturn(
                new AuthResponse(
                        new AuthUserDto("1", "Karthik Nair", "karthik@payledger.in", "CUSTOMER"),
                        "eyJhbGciOiJSUzI1NiJ9.test.sig"
                )
        );

        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "email": "karthik@payledger.in",
                                  "password": "Password@123"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user.id").value("1"))
                .andExpect(jsonPath("$.token").value("eyJhbGciOiJSUzI1NiJ9.test.sig"));
    }

    @Test
    void login_returns401_whenCredentialsAreInvalid() throws Exception {
        when(userService.login(any(LoginRequest.class)))
                .thenThrow(new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid email or password."));

        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "email": "karthik@payledger.in",
                                  "password": "WrongPassword"
                                }
                                """))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Invalid email or password."))
                .andExpect(jsonPath("$.statusCode").value(401));
    }

    @Test
    void signin_returns200AndTokens_forValidCredentials() throws Exception {
        when(userService.signin(any(SigninRequest.class))).thenReturn(
                new SigninResponse(
                        "eyJhbGciOiJSUzI1NiJ9.access.sig",
                        "refresh-token",
                        "Bearer",
                        900L,
                        "customer",
                        "karthik@payledger.in"
                )
        );

        mockMvc.perform(post("/api/v1/auth/signin")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "username": "karthik@payledger.in",
                                  "password": "Password@123",
                                  "realm": "customer"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").value("eyJhbGciOiJSUzI1NiJ9.access.sig"))
                .andExpect(jsonPath("$.refreshToken").value("refresh-token"))
                .andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.realm").value("customer"))
                .andExpect(jsonPath("$.username").value("karthik@payledger.in"));
    }

    @Test
    void signup_returns201Created_forValidPayload() throws Exception {
        when(userService.signup(any(SignupRequest.class))).thenReturn(
                new SignupResponse(
                        1L, "kc-uuid-1", "karthik", "Karthik Nair", "karthik@payledger.in",
                        "9876543212", "BASIC", "NOT_STARTED", "ACTIVE", "payledger-customers", "CUSTOMER"
                )
        );

        mockMvc.perform(post("/api/v1/auth/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "username": "karthik",
                                  "email": "karthik@payledger.in",
                                  "mobile": "9876543212",
                                  "firstName": "Karthik",
                                  "lastName": "Nair",
                                  "password": "Password@123",
                                  "role": "CUSTOMER"
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(1))
                .andExpect(jsonPath("$.username").value("karthik"))
                .andExpect(jsonPath("$.email").value("karthik@payledger.in"))
                .andExpect(jsonPath("$.role").value("CUSTOMER"));
    }
}
