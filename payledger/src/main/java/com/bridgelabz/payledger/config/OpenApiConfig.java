package com.bridgelabz.payledger.config;

import io.swagger.v3.oas.annotations.OpenAPIDefinition;
import io.swagger.v3.oas.annotations.enums.SecuritySchemeType;
import io.swagger.v3.oas.annotations.info.Info;
import io.swagger.v3.oas.annotations.security.SecurityScheme;
import io.swagger.v3.oas.annotations.servers.Server;
import org.springframework.context.annotation.Configuration;

/**
 * OpenAPI / Swagger UI metadata and Bearer JWT security scheme configuration.
 */
@Configuration
@OpenAPIDefinition(
        info = @Info(
                title = "PayLedger API",
                version = "v1",
                description = "PayLedger modular monolith backend API with multi-realm Keycloak authentication, double-entry ledger, Razorpay top-ups, P2P & merchant transfers, and paginated PDF/CSV statements."
        ),
        servers = {
                @Server(url = "http://localhost:8080", description = "Local Development Server")
        }
)
@SecurityScheme(
        name = "bearerAuth",
        type = SecuritySchemeType.HTTP,
        scheme = "bearer",
        bearerFormat = "JWT",
        description = "Keycloak JWT access token from POST /api/v1/auth/signin"
)
public class OpenApiConfig {
}