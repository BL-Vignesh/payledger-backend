package com.bridgelabz.payledger.security;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtDecoders;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.List;
import java.util.Map;

/**
 * Central Spring Security configuration for PayLedger.
 *
 * <h2>Architecture — Keycloak as the Identity Provider</h2>
 * <pre>
 *   Browser / App
 *       │
 *       │  1. Login → Keycloak (port 8180)
 *       │  2. Keycloak returns a signed JWT (access token)
 *       │
 *       ▼
 *   Spring Boot API (port 8080)
 *       │
 *       │  3. Request arrives with  Authorization: Bearer <JWT>
 *       │  4. MultiTenantJwtDecoder reads the "iss" claim → picks realm decoder
 *       │  5. Realm decoder fetches Keycloak's public key (JWKS endpoint) → verifies signature
 *       │  6. KeycloakRoleConverter maps realm_access.roles → Spring GrantedAuthority
 *       │  7. SecurityFilterChain checks the role against the endpoint rule
 *       │
 *       ▼
 *   Business logic runs (or 403 is returned)
 * </pre>
 *
 * <h2>Two Realms — Why?</h2>
 * <ul>
 *   <li><b>payledger-customers</b> — wallet users (CUSTOMER, MERCHANT).
 *       Short-lived tokens (15 min), PKCE flow, no MFA required.</li>
 *   <li><b>payledger-ops</b> — internal staff (OPS_AGENT, OPS_SUPERVISOR, RISK_ANALYST,
 *       FINANCE_ANALYST, PLATFORM_ADMIN, AUDITOR).
 *       MFA enforced, stricter password policy, audit-logged sessions.</li>
 * </ul>
 * Keeping them in separate realms means a compromised customer token <em>cannot</em>
 * reach any ops endpoint — the issuer won't match.
 *
 * <h2>Endpoint Access Rules (from SRS §3 Permission Matrix)</h2>
 * <pre>
 *  Endpoint prefix          Allowed roles
 *  ─────────────────────────────────────────────────────────────────
 *  /api/v1/auth/**          PUBLIC (OTP + PIN login — no token yet)
 *  /webhooks/**             PUBLIC (gateway callbacks — signature-verified inside)
 *  /actuator/health/**      PUBLIC (k8s liveness / readiness probes)
 *  /api/v1/wallet/**        CUSTOMER
 *  /api/v1/topups/**        CUSTOMER
 *  /api/v1/transfers/**     CUSTOMER
 *  /api/v1/merchant-payments/** CUSTOMER
 *  /api/v1/refunds/**       CUSTOMER, MERCHANT
 *  /api/v1/kyc/status       CUSTOMER (own status)
 *  /api/v1/kyc/submissions  CUSTOMER (upload), OPS_AGENT (review), OPS_SUPERVISOR (decide)
 *  /api/v1/ops/**           OPS_AGENT, OPS_SUPERVISOR, RISK_ANALYST,
 *                           FINANCE_ANALYST, PLATFORM_ADMIN, AUDITOR
 *  /api/v1/risk/**          RISK_ANALYST, PLATFORM_ADMIN
 *  /api/v1/recon/**         FINANCE_ANALYST, PLATFORM_ADMIN
 *  /api/v1/ledger/**        FINANCE_ANALYST, AUDITOR, OPS_SUPERVISOR, PLATFORM_ADMIN
 *  anything else            authenticated (catch-all)
 * </pre>
 *
 * Fine-grained rules (e.g. maker ≠ checker) are enforced with {@code @PreAuthorize}
 * in the service layer, not here.
 */
@Configuration
@EnableWebSecurity
@EnableMethodSecurity          // enables @PreAuthorize / @PostAuthorize in services
public class SecurityConfig {

    // ─────────────────────────────────────────────────────────────────────────
    // 1.  One JwtDecoder per Keycloak realm
    //
    //     JwtDecoders.fromIssuerLocation() calls Keycloak's OpenID Connect
    //     discovery endpoint ({issuerUri}/.well-known/openid-configuration) on
    //     startup to fetch the JWKS URI, then caches the public keys and uses
    //     them to verify every token locally (no extra network call per request).
    // ─────────────────────────────────────────────────────────────────────────

    @Bean("customerJwtDecoder")
    JwtDecoder customerJwtDecoder(
            @Value("${payledger.security.keycloak.customer-issuer-uri}") String issuerUri) {
        return JwtDecoders.fromIssuerLocation(issuerUri);
    }

    @Bean("opsJwtDecoder")
    JwtDecoder opsJwtDecoder(
            @Value("${payledger.security.keycloak.ops-issuer-uri}") String issuerUri) {
        return JwtDecoders.fromIssuerLocation(issuerUri);
    }

    // ─────────────────────────────────────────────────────────────────────────
    // 2.  Multi-tenant decoder — routes by the "iss" claim inside the token
    // ─────────────────────────────────────────────────────────────────────────

    @Bean
    JwtDecoder multiTenantJwtDecoder(
            @Qualifier("customerJwtDecoder") JwtDecoder customerDecoder,
            @Qualifier("opsJwtDecoder")      JwtDecoder opsDecoder,
            @Value("${payledger.security.keycloak.customer-issuer-uri}") String customerIssuer,
            @Value("${payledger.security.keycloak.ops-issuer-uri}")      String opsIssuer) {

        return new MultiTenantJwtDecoder(Map.of(
                customerIssuer, customerDecoder,
                opsIssuer,      opsDecoder
        ));
    }

    // ─────────────────────────────────────────────────────────────────────────
    // 3.  HTTP Security filter chain
    // ─────────────────────────────────────────────────────────────────────────

    @Bean
    SecurityFilterChain filterChain(
            HttpSecurity http,
            JwtDecoder multiTenantJwtDecoder,
            KeycloakRoleConverter roleConverter) throws Exception {

        http
            // Enable CORS for React frontends (Vite :5173, CRA :3000, Ops :3001)
            .cors(Customizer.withDefaults())

            // REST API → no CSRF tokens needed (stateless, JWT-authenticated)
            .csrf(AbstractHttpConfigurer::disable)

            // No server-side HTTP sessions — every request must carry its own JWT
            .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))

            // ── Endpoint authorization ────────────────────────────────────────
            .authorizeHttpRequests(auth -> auth

                // ── PUBLIC ───────────────────────────────────────────────────
                .requestMatchers("/api/v1/auth/**").permitAll()
                .requestMatchers("/error").permitAll()
                // Webhooks are verified by HMAC signature inside the handler,
                // not by a user JWT, so they must be open here.
                .requestMatchers("/webhooks/**").permitAll()
                .requestMatchers("/actuator/health/**").permitAll()
                .requestMatchers("/actuator/info").permitAll()

                // ── CUSTOMER endpoints ────────────────────────────────────────
                .requestMatchers("/api/v1/wallet/**").hasRole("CUSTOMER")
                .requestMatchers("/api/v1/topups/**").hasRole("CUSTOMER")
                .requestMatchers("/api/v1/merchants/**").hasRole("CUSTOMER")
                .requestMatchers("/api/v1/transfers/**").hasRole("CUSTOMER")
                .requestMatchers("/api/v1/merchant-payments/**").hasRole("CUSTOMER")
                // Refunds: customer sees their own refunds; merchant initiates refunds
                .requestMatchers("/api/v1/refunds/**").hasAnyRole("CUSTOMER", "MERCHANT")

                // ── KYC — both customers (self-service) and staff (review) ───
                .requestMatchers("/api/v1/kyc/status").hasRole("CUSTOMER")
                .requestMatchers("/api/v1/kyc/submissions").hasAnyRole(
                        "CUSTOMER", "OPS_AGENT", "OPS_SUPERVISOR")
                .requestMatchers("/api/v1/kyc/**").hasAnyRole(
                        "CUSTOMER", "OPS_AGENT", "OPS_SUPERVISOR")

                // ── OPS console (all staff roles can reach /ops/*) ───────────
                .requestMatchers("/api/v1/ops/**").hasAnyRole(
                        "OPS_AGENT", "OPS_SUPERVISOR",
                        "RISK_ANALYST", "FINANCE_ANALYST",
                        "PLATFORM_ADMIN", "AUDITOR")

                // ── Risk / fraud queue ────────────────────────────────────────
                .requestMatchers("/api/v1/risk/**").hasAnyRole("RISK_ANALYST", "PLATFORM_ADMIN")

                // ── Reconciliation ────────────────────────────────────────────
                .requestMatchers("/api/v1/recon/**").hasAnyRole("FINANCE_ANALYST", "PLATFORM_ADMIN")

                // ── Ledger / trial balance (customers see own journals; ops/auditors see all) ─
                .requestMatchers("/api/v1/ledger/journals/**").hasAnyRole(
                        "CUSTOMER", "MERCHANT", "FINANCE_ANALYST", "AUDITOR", "OPS_SUPERVISOR", "PLATFORM_ADMIN")
                .requestMatchers("/api/v1/ledger/**").hasAnyRole(
                        "FINANCE_ANALYST", "AUDITOR", "OPS_SUPERVISOR", "PLATFORM_ADMIN")

                // ── Catch-all — anything else still needs a valid JWT ─────────
                .anyRequest().authenticated()
            )

            // ── Configure as an OAuth2 Resource Server ───────────────────────
            .oauth2ResourceServer(oauth2 -> oauth2
                .jwt(jwt -> jwt
                    // Use our multi-tenant decoder (handles both realms)
                    .decoder(multiTenantJwtDecoder)
                    // Extract roles from realm_access.roles instead of "scope"
                    .jwtAuthenticationConverter(roleConverter)
                )
            );

        return http.build();
    }

    @Bean
    CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration config = new CorsConfiguration();
        config.setAllowedOrigins(List.of(
                "http://localhost:5173",
                "http://localhost:3000",
                "http://localhost:3001"
        ));
        config.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        config.setAllowedHeaders(List.of("*"));
        config.setAllowCredentials(true);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", config);
        return source;
    }
}
