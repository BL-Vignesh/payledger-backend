package com.bridgelabz.payledger.security;

import com.bridgelabz.payledger.config.RazorpayProperties;
import com.bridgelabz.payledger.config.StatementProperties;
import jakarta.servlet.DispatcherType;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authorization.AuthorityAuthorizationManager;
import org.springframework.security.authorization.AuthorizationManagers;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationProvider;
import org.springframework.security.oauth2.server.resource.authentication.JwtIssuerAuthenticationManagerResolver;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import tools.jackson.databind.ObjectMapper;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

/**
 * Stateless multi-realm OAuth2 Resource Server security configuration for PayLedger.
 * <p>
 * Supports both {@code payledger-customer} and {@code payledger-staff} Keycloak realms in a
 * single Spring Boot modular monolith using an explicit trusted issuer allowlist.
 */
@Configuration
@EnableWebSecurity
@EnableMethodSecurity
@EnableConfigurationProperties({
        KeycloakSecurityProperties.class,
        CorsProperties.class,
        RazorpayProperties.class,
        StatementProperties.class
})
public class SecurityConfig {

    @Bean
    @ConditionalOnMissingBean
    public KeycloakJwtDecoderFactory keycloakJwtDecoderFactory() {
        return new NimbusKeycloakJwtDecoderFactory();
    }

    @Bean
    public KeycloakJwtAuthenticationConverter keycloakJwtAuthenticationConverter(
            KeycloakSecurityProperties properties
    ) {
        return new KeycloakJwtAuthenticationConverter(properties);
    }

    @Bean
    public JwtIssuerAuthenticationManagerResolver jwtIssuerAuthenticationManagerResolver(
            KeycloakSecurityProperties properties,
            KeycloakJwtDecoderFactory decoderFactory,
            KeycloakJwtAuthenticationConverter jwtAuthenticationConverter
    ) {
        AuthenticationManager customerAuthManager = buildRealmAuthenticationManager(
                properties.customerIssuer(),
                properties.audience(),
                decoderFactory,
                jwtAuthenticationConverter
        );
        AuthenticationManager staffAuthManager = buildRealmAuthenticationManager(
                properties.staffIssuer(),
                properties.audience(),
                decoderFactory,
                jwtAuthenticationConverter
        );

        // Explicit trusted issuer allowlist: unknown issuers resolve to null and are rejected with 401.
        Map<String, AuthenticationManager> trustedIssuers = Map.of(
                properties.customerIssuer(), customerAuthManager,
                properties.staffIssuer(), staffAuthManager
        );

        return new JwtIssuerAuthenticationManagerResolver(
                issuer -> trustedIssuers.get(KeycloakSecurityProperties.normalizeIssuer(issuer))
        );
    }

    @Bean
    public SecurityFilterChain securityFilterChain(
            HttpSecurity http,
            JwtIssuerAuthenticationManagerResolver authenticationManagerResolver,
            CorsConfigurationSource corsConfigurationSource,
            ObjectMapper objectMapper
    ) throws Exception {
        RestAuthenticationEntryPoint authenticationEntryPoint = new RestAuthenticationEntryPoint(objectMapper);
        RestAccessDeniedHandler accessDeniedHandler = new RestAccessDeniedHandler(objectMapper);

        http
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                // Stateless bearer-token REST API: CSRF protection for cookie-based sessions is disabled.
                .csrf(AbstractHttpConfigurer::disable)
                .cors(cors -> cors.configurationSource(corsConfigurationSource))
                .exceptionHandling(ex -> ex
                        .authenticationEntryPoint(authenticationEntryPoint)
                        .accessDeniedHandler(accessDeniedHandler)
                )
                .authorizeHttpRequests(auth -> auth
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        .requestMatchers(HttpMethod.OPTIONS, "/**").permitAll()
                        .requestMatchers("/api/v1/auth/signup", "/api/v1/auth/signin", "/api/v1/public/**").permitAll()
                        .requestMatchers("/api/v1/webhooks/razorpay").permitAll()
                        .requestMatchers("/actuator/health", "/actuator/health/**", "/actuator/info").permitAll()
                        .requestMatchers("/v3/api-docs/**", "/v3/api-docs.yaml", "/swagger-ui.html", "/swagger-ui/**").permitAll()
                        .requestMatchers(
                                "/api/v1/wallet/**",
                                "/api/v1/payments/**",
                                "/api/v1/transfers/**",
                                "/api/v1/merchants/**",
                                "/api/v1/statements/**"
                        ).access(AuthorizationManagers.allOf(
                                AuthorityAuthorizationManager.hasAuthority(KeycloakRealm.REALM_CUSTOMER_AUTHORITY),
                                AuthorityAuthorizationManager.hasAnyRole("CUSTOMER", "MERCHANT")
                        ))
                        .requestMatchers("/api/v1/ledger/journals/**").access(AuthorizationManagers.anyOf(
                                AuthorizationManagers.allOf(
                                        AuthorityAuthorizationManager.hasAuthority(KeycloakRealm.REALM_CUSTOMER_AUTHORITY),
                                        AuthorityAuthorizationManager.hasAnyRole("CUSTOMER", "MERCHANT")
                                ),
                                AuthorizationManagers.allOf(
                                        AuthorityAuthorizationManager.hasAuthority(KeycloakRealm.REALM_STAFF_AUTHORITY),
                                        AuthorityAuthorizationManager.hasAnyRole(
                                                "PLATFORM_ADMIN",
                                                "OPERATIONS_MAKER",
                                                "OPERATIONS_CHECKER",
                                                "COMPLIANCE_OFFICER",
                                                "FINANCE_OFFICER",
                                                "AUDITOR"
                                        )
                                )
                        ))
                        .requestMatchers("/api/v1/customer/**").access(AuthorizationManagers.allOf(
                                AuthorityAuthorizationManager.hasAuthority(KeycloakRealm.REALM_CUSTOMER_AUTHORITY),
                                AuthorityAuthorizationManager.hasRole("CUSTOMER")
                        ))
                        .requestMatchers("/api/v1/merchant/**").access(AuthorizationManagers.allOf(
                                AuthorityAuthorizationManager.hasAuthority(KeycloakRealm.REALM_CUSTOMER_AUTHORITY),
                                AuthorityAuthorizationManager.hasRole("MERCHANT")
                        ))
                        .requestMatchers("/api/v1/admin/**").access(AuthorizationManagers.allOf(
                                AuthorityAuthorizationManager.hasAuthority(KeycloakRealm.REALM_STAFF_AUTHORITY),
                                AuthorityAuthorizationManager.hasRole("PLATFORM_ADMIN")
                        ))
                        .requestMatchers("/api/v1/staff/**", "/api/v1/ops/kyc/**").access(AuthorizationManagers.allOf(
                                AuthorityAuthorizationManager.hasAuthority(KeycloakRealm.REALM_STAFF_AUTHORITY),
                                AuthorityAuthorizationManager.hasAnyRole(
                                        "PLATFORM_ADMIN",
                                        "OPERATIONS_MAKER",
                                        "OPERATIONS_CHECKER",
                                        "COMPLIANCE_OFFICER",
                                        "FINANCE_OFFICER",
                                        "AUDITOR"
                                )
                        ))
                        .anyRequest().authenticated()
                )
                .oauth2ResourceServer(oauth2 -> oauth2
                        .authenticationManagerResolver(authenticationManagerResolver)
                        .authenticationEntryPoint(authenticationEntryPoint)
                        .accessDeniedHandler(accessDeniedHandler)
                );

        return http.build();
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource(CorsProperties corsProperties) {
        List<String> origins = Arrays.stream(corsProperties.allowedOrigin().split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toList();

        CorsConfiguration configuration = new CorsConfiguration();
        configuration.setAllowedOrigins(origins);
        configuration.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        configuration.setAllowedHeaders(List.of(
                "Authorization",
                "Content-Type",
                "Idempotency-Key",
                "X-Razorpay-Signature",
                "X-Razorpay-Event-Id",
                "X-Requested-With",
                "Accept",
                "Origin",
                "Cache-Control"
        ));
        configuration.setExposedHeaders(List.of("WWW-Authenticate", "Content-Disposition", "X-Checksum-SHA256"));
        configuration.setAllowCredentials(true);
        configuration.setMaxAge(3600L);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", configuration);
        return source;
    }

    private static AuthenticationManager buildRealmAuthenticationManager(
            String expectedIssuer,
            String expectedAudience,
            KeycloakJwtDecoderFactory decoderFactory,
            KeycloakJwtAuthenticationConverter jwtAuthenticationConverter
    ) {
        OAuth2TokenValidator<Jwt> validator = new DelegatingOAuth2TokenValidator<>(
                JwtValidators.createDefaultWithIssuer(expectedIssuer),
                new AudienceValidator(expectedAudience),
                new AccessTokenOnlyValidator()
        );
        JwtDecoder decoder = decoderFactory.createDecoder(expectedIssuer, validator);
        JwtAuthenticationProvider provider = new JwtAuthenticationProvider(decoder);
        provider.setJwtAuthenticationConverter(jwtAuthenticationConverter);
        return provider::authenticate;
    }
}
