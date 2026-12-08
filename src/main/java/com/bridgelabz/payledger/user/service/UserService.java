package com.bridgelabz.payledger.user.service;

import com.bridgelabz.payledger.user.AuthDtos.AuthResponse;
import com.bridgelabz.payledger.user.AuthDtos.LoginRequest;
import com.bridgelabz.payledger.user.AuthDtos.RegisterRequest;
import com.bridgelabz.payledger.user.AuthDtos.RegisterResponse;
import com.bridgelabz.payledger.user.AuthDtos.SigninRequest;
import com.bridgelabz.payledger.user.AuthDtos.SigninResponse;
import com.bridgelabz.payledger.user.AuthDtos.SignupRequest;
import com.bridgelabz.payledger.user.AuthDtos.SignupResponse;

/**
 * Service contract for customer/merchant registration and authentication.
 */
public interface UserService {

    RegisterResponse register(RegisterRequest request);

    AuthResponse login(LoginRequest request);

    SignupResponse signup(SignupRequest request);

    SigninResponse signin(SigninRequest request);
}
