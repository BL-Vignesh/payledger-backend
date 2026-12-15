package com.bridgelabz.payledger;

import com.bridgelabz.payledger.dto.SigninResponse;
import com.bridgelabz.payledger.entity.Account;
import com.bridgelabz.payledger.entity.AppUser;
import com.bridgelabz.payledger.entity.FraudCase;
import com.bridgelabz.payledger.entity.GatewayWebhookLog;
import com.bridgelabz.payledger.entity.Hold;
import com.bridgelabz.payledger.entity.JournalEntry;
import com.bridgelabz.payledger.entity.KnownPayee;
import com.bridgelabz.payledger.entity.PaymentIntent;
import com.bridgelabz.payledger.entity.Posting;
import com.bridgelabz.payledger.entity.SagaStepLog;
import com.bridgelabz.payledger.entity.StatementRequest;
import com.bridgelabz.payledger.entity.Tier;
import com.bridgelabz.payledger.entity.Transfer;
import com.bridgelabz.payledger.repository.AccountRepository;
import com.bridgelabz.payledger.repository.AppUserRepository;
import com.bridgelabz.payledger.repository.BalanceSnapshotRepository;
import com.bridgelabz.payledger.repository.FraudCaseRepository;
import com.bridgelabz.payledger.repository.GatewayWebhookLogRepository;
import com.bridgelabz.payledger.repository.HoldRepository;
import com.bridgelabz.payledger.repository.JournalEntryRepository;
import com.bridgelabz.payledger.repository.KnownPayeeRepository;
import com.bridgelabz.payledger.repository.MerchantQrRepository;
import com.bridgelabz.payledger.repository.MerchantRepository;
import com.bridgelabz.payledger.repository.PaymentIntentRepository;
import com.bridgelabz.payledger.repository.PinOtpChallengeRepository;
import com.bridgelabz.payledger.repository.PostingRepository;
import com.bridgelabz.payledger.repository.ProfileKycRepository;
import com.bridgelabz.payledger.repository.SagaStepLogRepository;
import com.bridgelabz.payledger.repository.StatementRequestRepository;
import com.bridgelabz.payledger.repository.TierRepository;
import com.bridgelabz.payledger.repository.TransferRepository;
import com.bridgelabz.payledger.security.CurrentUser;
import com.bridgelabz.payledger.security.KeycloakJwtDecoderFactory;
import com.bridgelabz.payledger.security.KeycloakSecurityProperties;
import com.bridgelabz.payledger.service.KeycloakAdminService;
import com.bridgelabz.payledger.service.RazorpayGatewayService;
import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class KeycloakSecurityIntegrationTest {

    private static final String CUSTOMER_ISSUER = "http://localhost:8180/realms/payledger-customer";
    private static final String STAFF_ISSUER = "http://localhost:8180/realms/payledger-staff";
    private static final String UNKNOWN_ISSUER = "http://untrusted.example.com/realms/fake";
    private static final String API_AUDIENCE = "payledger-api";

    private static final RSAKey CUSTOMER_KEY = generateRsaKey("customer-key-1");
    private static final RSAKey STAFF_KEY = generateRsaKey("staff-key-1");
    private static final RSAKey ROGUE_KEY = generateRsaKey("rogue-key-1");

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private KeycloakAdminService keycloakAdminService;

    @MockitoBean
    private AppUserRepository appUserRepository;

    @MockitoBean
    private TierRepository tierRepository;

    @MockitoBean
    private AccountRepository accountRepository;

    @MockitoBean
    private BalanceSnapshotRepository balanceSnapshotRepository;

    @MockitoBean
    private JournalEntryRepository journalEntryRepository;

    @MockitoBean
    private PostingRepository postingRepository;

    @MockitoBean
    private PaymentIntentRepository paymentIntentRepository;

    @MockitoBean
    private GatewayWebhookLogRepository gatewayWebhookLogRepository;

    @MockitoBean
    private HoldRepository holdRepository;

    @MockitoBean
    private TransferRepository transferRepository;

    @MockitoBean
    private SagaStepLogRepository sagaStepLogRepository;

    @MockitoBean
    private KnownPayeeRepository knownPayeeRepository;

    @MockitoBean
    private FraudCaseRepository fraudCaseRepository;

    @MockitoBean
    private MerchantRepository merchantRepository;

    @MockitoBean
    private MerchantQrRepository merchantQrRepository;

    @MockitoBean
    private StatementRequestRepository statementRequestRepository;

    @MockitoBean
    private ProfileKycRepository profileKycRepository;

    @MockitoBean
    private PinOtpChallengeRepository pinOtpChallengeRepository;

    @MockitoBean
    private JavaMailSender javaMailSender;

    @MockitoSpyBean
    private RazorpayGatewayService razorpayGatewayService;

    @TestConfiguration
    static class TestSecuritySupportConfig {

        @Bean
        @Primary
        KeycloakJwtDecoderFactory testKeycloakJwtDecoderFactory() {
            return (issuer, validator) -> {
                RSAKey key = issuer.equals(CUSTOMER_ISSUER) ? CUSTOMER_KEY : STAFF_KEY;
                try {
                    NimbusJwtDecoder decoder = NimbusJwtDecoder.withPublicKey(key.toRSAPublicKey()).build();
                    decoder.setJwtValidator(validator);
                    return decoder;
                } catch (Exception ex) {
                    throw new IllegalStateException("Failed to build test NimbusJwtDecoder", ex);
                }
            };
        }

        @RestController
        static class ProtectedProbeController {

            private final KeycloakSecurityProperties properties;

            ProtectedProbeController(KeycloakSecurityProperties properties) {
                this.properties = properties;
            }

            @GetMapping("/api/v1/customer/probe")
            @PreAuthorize("hasAuthority('REALM_CUSTOMER') and hasRole('CUSTOMER')")
            ResponseEntity<CurrentUser> customerProbe(Authentication auth) {
                return ResponseEntity.ok(CurrentUser.from(auth, properties));
            }

            @GetMapping("/api/v1/staff/probe")
            @PreAuthorize("hasAuthority('REALM_STAFF') and hasRole('PLATFORM_ADMIN')")
            ResponseEntity<CurrentUser> staffProbe(Authentication auth) {
                return ResponseEntity.ok(CurrentUser.from(auth, properties));
            }
        }
    }

    @Test
    void signupProvisionsUserInKeycloakAndPersistsToAppUser() throws Exception {
        when(appUserRepository.existsByUsernameIgnoreCase("new_cust_01")).thenReturn(false);
        when(appUserRepository.existsByEmailIgnoreCase("new_cust_01@payledger.local")).thenReturn(false);
        when(appUserRepository.existsByMobile("9876543210")).thenReturn(false);
        when(keycloakAdminService.provisionCustomerRealmUser(
                eq("new_cust_01"),
                eq("new_cust_01@payledger.local"),
                eq("9876543210"),
                eq("New"),
                eq("Customer"),
                any(char[].class),
                eq("CUSTOMER")
        )).thenReturn("kc-user-uuid-1");
        when(appUserRepository.save(any(AppUser.class))).thenAnswer(inv -> {
            AppUser u = inv.getArgument(0);
            u.setId(101L);
            return u;
        });

        mockMvc.perform(post("/api/v1/auth/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "username": "new_cust_01",
                                  "email": "new_cust_01@payledger.local",
                                  "mobile": "9876543210",
                                  "firstName": "New",
                                  "lastName": "Customer",
                                  "password": "TempPass@123"
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(101))
                .andExpect(jsonPath("$.keycloakUserId").value("kc-user-uuid-1"))
                .andExpect(jsonPath("$.name").value("New Customer"))
                .andExpect(jsonPath("$.mobile").value("9876543210"))
                .andExpect(jsonPath("$.tierCode").value("BASIC"))
                .andExpect(jsonPath("$.kycStatus").value("NOT_STARTED"))
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.realm").value("payledger-customer"))
                .andExpect(jsonPath("$.role").value("CUSTOMER"));

        verify(appUserRepository).save(any(AppUser.class));
    }

    @Test
    void signupRejectsDuplicateUsernameMobileAndInvalidRole() throws Exception {
        when(appUserRepository.existsByUsernameIgnoreCase("existing_user")).thenReturn(true);

        mockMvc.perform(post("/api/v1/auth/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "username": "existing_user",
                                  "email": "existing@payledger.local",
                                  "mobile": "9876543211",
                                  "firstName": "Existing",
                                  "lastName": "User",
                                  "password": "TempPass@123"
                                }
                                """))
                .andExpect(status().isConflict());

        mockMvc.perform(post("/api/v1/auth/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "username": "attacker",
                                  "email": "attacker@payledger.local",
                                  "mobile": "9876543212",
                                  "firstName": "Bad",
                                  "lastName": "Actor",
                                  "password": "TempPass@123",
                                  "role": "PLATFORM_ADMIN"
                                }
                                """))
                .andExpect(status().isBadRequest());
    }

    @Test
    void publicSigninReturnsKeycloakTokenWhenUserExists() throws Exception {
        when(keycloakAdminService.authenticateUser(
                eq("customer_test"), any(char[].class), eq("customer")
        )).thenReturn(new SigninResponse(
                "mock.access.jwt", "mock.refresh.jwt", "Bearer", 300L, "payledger-customer", "customer_test"
        ));
        when(appUserRepository.findByUsernameIgnoreCaseAndRealmName("customer_test", "payledger-customer"))
                .thenReturn(Optional.empty());
        when(keycloakAdminService.findRealmUser("payledger-customer", "customer_test"))
                .thenReturn(Optional.of(new KeycloakAdminService.KeycloakUserRecord(
                        "kc-cust-test", "customer_test", "customer_test@payledger.local",
                        "Customer", "Test", true, "payledger-customer", "CUSTOMER", null
                )));
        when(appUserRepository.findByKeycloakUserId("kc-cust-test")).thenReturn(Optional.empty());
        when(appUserRepository.save(any(AppUser.class))).thenAnswer(inv -> inv.getArgument(0));

        mockMvc.perform(post("/api/v1/auth/signin")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "username": "customer_test",
                                  "password": "Customer@123",
                                  "realm": "customer"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").value("mock.access.jwt"))
                .andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.realm").value("payledger-customer"))
                .andExpect(jsonPath("$.username").value("customer_test"));
    }

    @Test
    void publicSigninSupportsEmailInEmailOrUsernameFieldAndRequiresIdentifier() throws Exception {
        when(keycloakAdminService.authenticateUser(
                eq("customer_test@payledger.local"), any(char[].class), eq("customer")
        )).thenReturn(new SigninResponse(
                "mock.email.jwt", "mock.refresh.jwt", "Bearer", 300L, "payledger-customer", "customer_test"
        ));
        AppUser existing = new AppUser();
        existing.setId(2L);
        existing.setUsername("customer_test");
        existing.setRealmName("payledger-customer");
        when(appUserRepository.findByUsernameIgnoreCaseAndRealmName("customer_test", "payledger-customer"))
                .thenReturn(Optional.of(existing));
        when(appUserRepository.save(any(AppUser.class))).thenAnswer(inv -> inv.getArgument(0));

        mockMvc.perform(post("/api/v1/auth/signin")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "email": "customer_test@payledger.local",
                                  "password": "Customer@123",
                                  "realm": "customer"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").value("mock.email.jwt"))
                .andExpect(jsonPath("$.username").value("customer_test"));

        mockMvc.perform(post("/api/v1/auth/signin")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "username": "customer_test@payledger.local",
                                  "password": "Customer@123",
                                  "realm": "customer"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").value("mock.email.jwt"))
                .andExpect(jsonPath("$.username").value("customer_test"));

        mockMvc.perform(post("/api/v1/auth/signin")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "password": "Customer@123",
                                  "realm": "customer"
                                }
                                """))
                .andExpect(status().isBadRequest());
    }

    @Test
    void publicSigninReturns401WhenUserNotPresentInKeycloak() throws Exception {
        when(keycloakAdminService.authenticateUser(
                eq("missing_user"), any(char[].class), eq("customer")
        )).thenThrow(new BadCredentialsException("Invalid username or password"));

        mockMvc.perform(post("/api/v1/auth/signin")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "username": "missing_user",
                                  "password": "WrongPassword",
                                  "realm": "customer"
                                }
                                """))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));
    }

    @Test
    void unknownPublicRouteReturns404InsteadOf401ErrorMask() throws Exception {
        mockMvc.perform(get("/api/v1/public/does-not-exist"))
                .andExpect(status().isNotFound());
    }

    @Test
    void validCustomerJwtPassesMultiRealmResourceServerValidation() throws Exception {
        String token = mintAccessToken(
                CUSTOMER_KEY, CUSTOMER_ISSUER, "cust-sub-1", "customer_test",
                List.of(API_AUDIENCE), List.of("CUSTOMER"), Instant.now().plusSeconds(300)
        );

        mockMvc.perform(get("/api/v1/customer/probe")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.realm").value("CUSTOMER"))
                .andExpect(jsonPath("$.roles[0]").value("CUSTOMER"));
    }

    @Test
    void validStaffJwtPassesAndRespectsRealmIsolation() throws Exception {
        String staffToken = mintAccessToken(
                STAFF_KEY, STAFF_ISSUER, "staff-sub-1", "admin_test",
                List.of(API_AUDIENCE), List.of("PLATFORM_ADMIN"), Instant.now().plusSeconds(300)
        );

        mockMvc.perform(get("/api/v1/staff/probe")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + staffToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.realm").value("STAFF"));

        mockMvc.perform(get("/api/v1/customer/probe")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + staffToken))
                .andExpect(status().isForbidden());
    }

    @Test
    void invalidExpiredUnknownIssuerWrongAudienceAndIdTokensReturn401() throws Exception {
        mockMvc.perform(get("/api/v1/customer/probe"))
                .andExpect(status().isUnauthorized());

        String rogueToken = mintAccessToken(
                ROGUE_KEY, CUSTOMER_ISSUER, "cust-sub-1", "customer_test",
                List.of(API_AUDIENCE), List.of("CUSTOMER"), Instant.now().plusSeconds(300)
        );
        mockMvc.perform(get("/api/v1/customer/probe")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + rogueToken))
                .andExpect(status().isUnauthorized());

        String expiredToken = mintAccessToken(
                CUSTOMER_KEY, CUSTOMER_ISSUER, "cust-sub-1", "customer_test",
                List.of(API_AUDIENCE), List.of("CUSTOMER"), Instant.now().minusSeconds(120)
        );
        mockMvc.perform(get("/api/v1/customer/probe")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + expiredToken))
                .andExpect(status().isUnauthorized());

        String unknownIssuerToken = mintAccessToken(
                CUSTOMER_KEY, UNKNOWN_ISSUER, "cust-sub-1", "attacker",
                List.of(API_AUDIENCE), List.of("CUSTOMER"), Instant.now().plusSeconds(300)
        );
        mockMvc.perform(get("/api/v1/customer/probe")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + unknownIssuerToken))
                .andExpect(status().isUnauthorized());

        String wrongAudienceToken = mintAccessToken(
                CUSTOMER_KEY, CUSTOMER_ISSUER, "cust-sub-1", "customer_test",
                List.of("wrong-api"), List.of("CUSTOMER"), Instant.now().plusSeconds(300)
        );
        mockMvc.perform(get("/api/v1/customer/probe")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + wrongAudienceToken))
                .andExpect(status().isUnauthorized());

        String idToken = mintIdToken(
                CUSTOMER_KEY, CUSTOMER_ISSUER, "cust-sub-1", "customer_test",
                List.of(API_AUDIENCE), List.of("CUSTOMER"), Instant.now().plusSeconds(300)
        );
        mockMvc.perform(get("/api/v1/customer/probe")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + idToken))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void corsAllowsConfiguredReactOriginAndRejectsOthers() throws Exception {
        mockMvc.perform(options("/api/v1/auth/signin")
                        .header(HttpHeaders.ORIGIN, "http://localhost:5173")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "POST")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "Authorization,Content-Type"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, "http://localhost:5173"));

        mockMvc.perform(options("/api/v1/transfers")
                        .header(HttpHeaders.ORIGIN, "http://localhost:5173")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "POST")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "Authorization,Content-Type,Idempotency-Key"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, "http://localhost:5173"))
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_HEADERS,
                        org.hamcrest.Matchers.containsString("Idempotency-Key")));

        mockMvc.perform(options("/api/v1/auth/signin")
                        .header(HttpHeaders.ORIGIN, "http://evil-origin.example.com")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "POST"))
                .andExpect(status().isForbidden());
    }

    @Test
    void platformAdminCanDisableUserInKeycloakAndDatabase() throws Exception {
        AppUser target = new AppUser();
        target.setId(101L);
        target.setKeycloakUserId("kc-cust-101");
        target.setUsername("new_cust_01");
        target.setName("New Customer");
        target.setRealmName("payledger-customer");
        target.setRole("CUSTOMER");
        target.setStatus("ACTIVE");

        when(appUserRepository.findById(101L)).thenReturn(Optional.of(target));
        when(appUserRepository.findByKeycloakUserId("b4c44b18-973d-4f58-bc96-5003e80c7c40"))
                .thenReturn(Optional.of(target));
        when(appUserRepository.save(any(AppUser.class))).thenAnswer(inv -> inv.getArgument(0));

        String adminToken = mintAccessToken(
                STAFF_KEY, STAFF_ISSUER, "staff-admin-1", "admin_test",
                List.of(API_AUDIENCE), List.of("PLATFORM_ADMIN"), Instant.now().plusSeconds(300)
        );

        mockMvc.perform(post("/api/v1/admin/users/101/disable")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(101))
                .andExpect(jsonPath("$.status").value("FROZEN"))
                .andExpect(jsonPath("$.keycloakEnabled").value(false));

        mockMvc.perform(post("/api/v1/admin/users/b4c44b18-973d-4f58-bc96-5003e80c7c40/disable")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "status": "CLOSED"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(101))
                .andExpect(jsonPath("$.status").value("CLOSED"))
                .andExpect(jsonPath("$.keycloakEnabled").value(false));

        verify(keycloakAdminService, times(2)).setUserEnabled("payledger-customer", "kc-cust-101", false);
        verify(appUserRepository, times(2)).save(target);
    }

    @Test
    void customerCannotDisableUserAndUnknownOrSelfFails() throws Exception {
        String customerToken = mintAccessToken(
                CUSTOMER_KEY, CUSTOMER_ISSUER, "cust-sub-1", "customer_test",
                List.of(API_AUDIENCE), List.of("CUSTOMER"), Instant.now().plusSeconds(300)
        );

        mockMvc.perform(post("/api/v1/admin/users/101/disable")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken))
                .andExpect(status().isForbidden());

        String adminToken = mintAccessToken(
                STAFF_KEY, STAFF_ISSUER, "staff-admin-1", "admin_test",
                List.of(API_AUDIENCE), List.of("PLATFORM_ADMIN"), Instant.now().plusSeconds(300)
        );

        when(appUserRepository.findById(999L)).thenReturn(Optional.empty());
        mockMvc.perform(post("/api/v1/admin/users/999/disable")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isNotFound());

        AppUser selfAdmin = new AppUser();
        selfAdmin.setId(15L);
        selfAdmin.setKeycloakUserId("staff-admin-1");
        selfAdmin.setUsername("admin_test");
        selfAdmin.setName("Admin Test");
        selfAdmin.setRealmName("payledger-staff");
        selfAdmin.setRole("PLATFORM_ADMIN");
        when(appUserRepository.findById(15L)).thenReturn(Optional.of(selfAdmin));

        mockMvc.perform(post("/api/v1/admin/users/15/disable")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isBadRequest());
    }

    @Test
    void swaggerOpenApiEndpointsArePubliclyAccessible() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.info.title").value("PayLedger API"))
                .andExpect(jsonPath("$.paths['/api/v1/auth/signup']").exists())
                .andExpect(jsonPath("$.paths['/api/v1/auth/signin']").exists())
                .andExpect(jsonPath("$.paths['/api/v1/wallet']").exists())
                .andExpect(jsonPath("$.paths['/api/v1/wallet/transactions']").exists())
                .andExpect(jsonPath("$.paths['/api/v1/wallet/topup']").exists())
                .andExpect(jsonPath("$.paths['/api/v1/wallet/kyc/upgrade']").exists())
                .andExpect(jsonPath("$.paths['/api/v1/wallet/pin']").exists())
                .andExpect(jsonPath("$.paths['/api/v1/wallet/pin/change/send-otp']").exists())
                .andExpect(jsonPath("$.paths['/api/v1/wallet/pin/change']").exists())
                .andExpect(jsonPath("$.paths['/api/v1/wallet/pin/forgot/send-otp']").exists())
                .andExpect(jsonPath("$.paths['/api/v1/wallet/pin/forgot']").exists())
                .andExpect(jsonPath("$.paths['/api/v1/wallet/pin/verify-otp']").exists())
                .andExpect(jsonPath("$.paths['/api/v1/wallet/kyc']").exists())
                .andExpect(jsonPath("$.paths['/api/v1/wallet/verification']").exists())
                .andExpect(jsonPath("$.paths['/api/v1/wallet/verification/send-otp']").exists())
                .andExpect(jsonPath("$.paths['/api/v1/wallet/verification/verify-otp']").exists())
                .andExpect(jsonPath("$.paths['/api/v1/ops/kyc']").exists())
                .andExpect(jsonPath("$.paths['/api/v1/ops/kyc/{submissionId}/decide']").exists())
                .andExpect(jsonPath("$.paths['/api/v1/public/mail/test-otp']").exists())
                .andExpect(jsonPath("$.paths['/api/v1/public/mail/assets/bridgelabz-logo']").exists())
                .andExpect(jsonPath("$.paths['/api/v1/transfers']").exists())
                .andExpect(jsonPath("$.paths['/api/v1/transfers/recipients']").exists())
                .andExpect(jsonPath("$.paths['/api/v1/merchants']").exists())
                .andExpect(jsonPath("$.paths['/api/v1/ledger/journals/{journalId}']").exists())
                .andExpect(jsonPath("$.paths['/api/v1/payments/razorpay/orders']").exists())
                .andExpect(jsonPath("$.paths['/api/v1/payments/razorpay/verify']").exists())
                .andExpect(jsonPath("$.paths['/api/v1/payments/razorpay/fail']").exists())
                .andExpect(jsonPath("$.paths['/api/v1/webhooks/razorpay']").exists())
                .andExpect(jsonPath("$.paths['/api/v1/statements']").exists())
                .andExpect(jsonPath("$.paths['/api/v1/statements/entries']").exists())
                .andExpect(jsonPath("$.paths['/api/v1/statements/{id}']").exists())
                .andExpect(jsonPath("$.paths['/api/v1/statements/{id}/download']").exists())
                .andExpect(jsonPath("$.paths['/api/v1/statements/download']").exists())
                .andExpect(jsonPath("$.paths['/api/v1/admin/users/{id}/disable']").exists());

        mockMvc.perform(get("/swagger-ui/index.html"))
                .andExpect(status().isOk());
    }

    @Test
    void razorpayOrderCreationVerificationAndWebhookSecurityWork() throws Exception {
        AppUser user = new AppUser();
        user.setId(2L);
        user.setKeycloakUserId("cust-sub-2");
        user.setUsername("customer_test");
        user.setName("Customer Test");
        user.setEmail("customer_test@payledger.local");
        user.setMobile("9876543210");
        user.setTierCode("FULL");
        user.setKycStatus("APPROVED");
        user.setStatus("ACTIVE");

        Account wallet = new Account();
        wallet.setId(20L);
        wallet.setAccountNo("AC10002");
        wallet.setOwnerType("USER");
        wallet.setOwnerId(2L);
        wallet.setType("USER_WALLET");
        wallet.setName("Customer Test");
        wallet.setStatus("ACTIVE");

        Account clearing = new Account();
        clearing.setId(2L);
        clearing.setAccountNo("PLT-1200");
        clearing.setOwnerType("PLATFORM");
        clearing.setType("GATEWAY_CLEARING");
        clearing.setName("Gateway clearing");
        clearing.setStatus("ACTIVE");

        Tier fullTier = new Tier();
        fullTier.setCode("FULL");
        fullTier.setName("Full KYC");
        fullTier.setBalanceCap(20_000_000L);
        fullTier.setMonthlyLoadLimit(20_000_000L);
        fullTier.setP2pDailyLimit(5_000_000L);
        fullTier.setTxnCountDaily(20);
        fullTier.setP2pAllowed(true);

        when(appUserRepository.findByKeycloakUserId("cust-sub-2")).thenReturn(Optional.of(user));
        when(accountRepository.findByOwnerTypeAndOwnerIdAndType("USER", 2L, "USER_WALLET"))
                .thenReturn(Optional.of(wallet));
        when(accountRepository.findById(20L)).thenReturn(Optional.of(wallet));
        when(accountRepository.findByAccountNo("PLT-1200")).thenReturn(Optional.of(clearing));
        when(tierRepository.findById("FULL")).thenReturn(Optional.of(fullTier));
        when(balanceSnapshotRepository.findBalanceByAccountId(20L)).thenReturn(0L, 100_000L);
        when(journalEntryRepository.sumTopupsSince(eq(20L), any())).thenReturn(0L);
        when(journalEntryRepository.countTxnsSince(eq(20L), any())).thenReturn(0L);
        when(journalEntryRepository.findRecentByAccountId(20L, 7)).thenReturn(List.of());

        doReturn(new RazorpayGatewayService.RazorpayGatewayOrder("order_test_1", 100_000L, "INR", "created"))
                .when(razorpayGatewayService)
                .createOrder(eq(100_000L), eq("INR"), any(), any());

        when(paymentIntentRepository.findByIdempotencyKey(any())).thenReturn(Optional.empty());
        when(paymentIntentRepository.saveAndFlush(any(PaymentIntent.class))).thenAnswer(inv -> {
            PaymentIntent pi = inv.getArgument(0);
            if (pi.getId() == null) {
                pi.setId(501L);
            }
            return pi;
        });

        String customerToken = mintAccessToken(
                CUSTOMER_KEY, CUSTOMER_ISSUER, "cust-sub-2", "customer_test",
                List.of(API_AUDIENCE), List.of("CUSTOMER"), Instant.now().plusSeconds(300)
        );

        mockMvc.perform(post("/api/v1/payments/razorpay/orders")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "amountPaise": 100000
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.orderId").value("order_test_1"))
                .andExpect(jsonPath("$.keyId").value("rzp_test_dummy"))
                .andExpect(jsonPath("$.amountPaise").value(100000))
                .andExpect(jsonPath("$.status").value("CREATED"));

        PaymentIntent createdIntent = new PaymentIntent();
        createdIntent.setId(501L);
        createdIntent.setUserId(2L);
        createdIntent.setWalletAccountId(20L);
        createdIntent.setAmount(100_000L);
        createdIntent.setGatewayOrderId("order_test_1");
        createdIntent.setStatus("CREATED");

        when(paymentIntentRepository.findByGatewayOrderId("order_test_1")).thenReturn(Optional.of(createdIntent));
        when(journalEntryRepository.saveAndFlush(any(JournalEntry.class))).thenAnswer(inv -> {
            JournalEntry je = inv.getArgument(0);
            je.setId(701L);
            je.setJournalNo(200001L);
            return je;
        });
        when(journalEntryRepository.findById(701L)).thenAnswer(inv -> {
            JournalEntry je = new JournalEntry();
            je.setId(701L);
            je.setJournalNo(200001L);
            je.setType("TOPUP");
            je.setReferenceType("PAYMENT_INTENT");
            je.setReferenceId("501");
            je.setPostedAt(Instant.now());
            return Optional.of(je);
        });
        when(postingRepository.saveAllAndFlush(anyList())).thenAnswer(inv -> inv.getArgument(0));
        when(postingRepository.findByJournalIdOrderByIdAsc(701L)).thenReturn(List.of());

        String validSig = RazorpayGatewayService.hmacSha256Hex("order_test_1|pay_test_1", "dummy_test_secret");
        doNothing().when(razorpayGatewayService).ensurePaymentCaptured("pay_test_1", 100_000L, "INR");
        mockMvc.perform(post("/api/v1/payments/razorpay/verify")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "razorpayOrderId": "order_test_1",
                                  "razorpayPaymentId": "pay_test_1",
                                  "razorpaySignature": "%s"
                                }
                                """.formatted(validSig)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CAPTURED"))
                .andExpect(jsonPath("$.journalId").value("JE-200001"))
                .andExpect(jsonPath("$.idempotentReplay").value(false));

        mockMvc.perform(post("/api/v1/payments/razorpay/verify")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "razorpayOrderId": "order_test_1",
                                  "razorpayPaymentId": "pay_test_1",
                                  "razorpaySignature": "%s"
                                }
                                """.formatted(validSig)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.idempotentReplay").value(true));

        String webhookBody = "{\"event\":\"payment.captured\",\"payload\":{\"payment\":{\"entity\":{\"id\":\"pay_test_1\",\"order_id\":\"order_test_1\"}}}}";
        String webhookSig = RazorpayGatewayService.hmacSha256Hex(webhookBody, "dummy_webhook_secret");
        when(gatewayWebhookLogRepository.findByGatewayAndGatewayEventId("RAZORPAY", "evt_rzp_1"))
                .thenReturn(Optional.empty());
        when(gatewayWebhookLogRepository.save(any(GatewayWebhookLog.class))).thenAnswer(inv -> inv.getArgument(0));

        mockMvc.perform(post("/api/v1/webhooks/razorpay")
                        .header("X-Razorpay-Signature", webhookSig)
                        .header("X-Razorpay-Event-Id", "evt_rzp_1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(webhookBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.signatureVerified").value(true));

        mockMvc.perform(post("/api/v1/webhooks/razorpay")
                        .header("X-Razorpay-Signature", "bad-sig")
                        .header("X-Razorpay-Event-Id", "evt_rzp_bad")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(webhookBody))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.signatureVerified").value(false));

        when(paymentIntentRepository.findByGatewayOrderId("order_topup_1")).thenReturn(Optional.empty());
        when(paymentIntentRepository.findByGatewayPaymentId("pay_topup_1")).thenReturn(Optional.empty());
        mockMvc.perform(post("/api/v1/wallet/topup")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "amountPaise": 50000,
                                  "orderId": "order_topup_1",
                                  "paymentId": "pay_topup_1"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.summary.currency").value("INR"))
                .andExpect(jsonPath("$.transaction.journalId").value("JE-200001"));
    }

    @Test
    void p2pTransferRecipientsSagaIdempotencyAndFraudHoldWork() throws Exception {
        AppUser sender = new AppUser();
        sender.setId(2L);
        sender.setKeycloakUserId("cust-sub-2");
        sender.setUsername("customer_test");
        sender.setName("Customer Test");
        sender.setEmail("customer_test@payledger.local");
        sender.setMobile("9876543210");
        sender.setTierCode("FULL");
        sender.setKycStatus("APPROVED");
        sender.setStatus("ACTIVE");
        sender.setRealmName("payledger-customer");

        AppUser recipient = new AppUser();
        recipient.setId(3L);
        recipient.setKeycloakUserId("cust-sub-3");
        recipient.setUsername("merchant_test");
        recipient.setName("Merchant Test");
        recipient.setEmail("merchant_test@payledger.local");
        recipient.setMobile("9876543211");
        recipient.setTierCode("FULL");
        recipient.setKycStatus("APPROVED");
        recipient.setStatus("ACTIVE");
        recipient.setRealmName("payledger-customer");

        Account senderWallet = new Account();
        senderWallet.setId(20L);
        senderWallet.setAccountNo("AC10002");
        senderWallet.setOwnerType("USER");
        senderWallet.setOwnerId(2L);
        senderWallet.setType("USER_WALLET");
        senderWallet.setName("Customer Test");
        senderWallet.setStatus("ACTIVE");

        Account receiverWallet = new Account();
        receiverWallet.setId(30L);
        receiverWallet.setAccountNo("AC10003");
        receiverWallet.setOwnerType("USER");
        receiverWallet.setOwnerId(3L);
        receiverWallet.setType("USER_WALLET");
        receiverWallet.setName("Merchant Test");
        receiverWallet.setStatus("ACTIVE");

        Tier fullTier = new Tier();
        fullTier.setCode("FULL");
        fullTier.setName("Full KYC");
        fullTier.setBalanceCap(20_000_000L);
        fullTier.setMonthlyLoadLimit(20_000_000L);
        fullTier.setP2pDailyLimit(5_000_000L);
        fullTier.setTxnCountDaily(20);
        fullTier.setP2pAllowed(true);

        when(appUserRepository.findByKeycloakUserId("cust-sub-2")).thenReturn(Optional.of(sender));
        when(appUserRepository.findById(3L)).thenReturn(Optional.of(recipient));
        when(appUserRepository.findByRealmNameAndStatusOrderByNameAsc("payledger-customer", "ACTIVE"))
                .thenReturn(List.of(sender, recipient));
        when(accountRepository.findByOwnerTypeAndOwnerIdAndType("USER", 2L, "USER_WALLET"))
                .thenReturn(Optional.of(senderWallet));
        when(accountRepository.findByOwnerTypeAndOwnerIdAndType("USER", 3L, "USER_WALLET"))
                .thenReturn(Optional.of(receiverWallet));
        when(accountRepository.findByOwnerTypeAndOwnerIdInAndType(eq("USER"), any(), eq("USER_WALLET")))
                .thenReturn(List.of(receiverWallet));
        when(accountRepository.findAllById(any())).thenReturn(List.of(senderWallet, receiverWallet));
        when(accountRepository.findById(20L)).thenReturn(Optional.of(senderWallet));
        when(accountRepository.findById(30L)).thenReturn(Optional.of(receiverWallet));
        when(tierRepository.findById("FULL")).thenReturn(Optional.of(fullTier));
        when(balanceSnapshotRepository.findBalanceByAccountId(20L)).thenReturn(2_000_000L);
        when(balanceSnapshotRepository.findBalanceByAccountId(30L)).thenReturn(50_000L);
        when(holdRepository.sumActiveHeldAmountByAccountId(eq(20L), any())).thenReturn(0L);
        when(journalEntryRepository.sumTopupsSince(eq(20L), any())).thenReturn(2_000_000L);
        when(journalEntryRepository.countTxnsSince(eq(20L), any())).thenReturn(0L);
        when(transferRepository.sumP2pSentSince(eq(20L), any())).thenReturn(0L);
        when(knownPayeeRepository.findByUserId(2L)).thenReturn(List.of());
        when(knownPayeeRepository.findByUserIdAndPayeeAccountId(2L, 30L)).thenReturn(Optional.empty());

        String customerToken = mintAccessToken(
                CUSTOMER_KEY, CUSTOMER_ISSUER, "cust-sub-2", "customer_test",
                List.of(API_AUDIENCE), List.of("CUSTOMER"), Instant.now().plusSeconds(300)
        );

        mockMvc.perform(get("/api/v1/transfers/recipients")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value("3"))
                .andExpect(jsonPath("$[0].walletId").value("AC10003"))
                .andExpect(jsonPath("$[0].name").value("Merchant Test"));

        String idemKey = "11111111-1111-1111-1111-111111111111";
        when(transferRepository.findByIdempotencyKey(any())).thenReturn(Optional.empty());
        when(transferRepository.saveAndFlush(any(Transfer.class))).thenAnswer(inv -> {
            Transfer t = inv.getArgument(0);
            if (t.getId() == null) {
                t.setId(91L);
                t.setTransferNo(90000001L);
            }
            return t;
        });
        when(holdRepository.saveAndFlush(any(Hold.class))).thenAnswer(inv -> {
            Hold h = inv.getArgument(0);
            if (h.getId() == null) {
                h.setId(41L);
            }
            return h;
        });
        when(sagaStepLogRepository.saveAndFlush(any(SagaStepLog.class))).thenAnswer(inv -> inv.getArgument(0));
        when(sagaStepLogRepository.findByTransferIdOrderByIdAsc(91L)).thenReturn(List.of());
        when(journalEntryRepository.saveAndFlush(any(JournalEntry.class))).thenAnswer(inv -> {
            JournalEntry je = inv.getArgument(0);
            je.setId(801L);
            je.setJournalNo(200010L);
            return je;
        });
        when(journalEntryRepository.findById(801L)).thenAnswer(inv -> {
            JournalEntry je = new JournalEntry();
            je.setId(801L);
            je.setJournalNo(200010L);
            je.setType("P2P_TRANSFER");
            je.setReferenceType("TRANSFER");
            je.setReferenceId("91");
            je.setPostedAt(Instant.now());
            return Optional.of(je);
        });
        when(postingRepository.saveAllAndFlush(anyList())).thenAnswer(inv -> inv.getArgument(0));
        when(postingRepository.findByJournalIdOrderByIdAsc(801L)).thenReturn(List.of());
        when(knownPayeeRepository.saveAndFlush(any(KnownPayee.class))).thenAnswer(inv -> inv.getArgument(0));

        // Transfer is blocked until sender configures an App PIN (no default test PIN)
        mockMvc.perform(post("/api/v1/transfers")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
                        .header("Idempotency-Key", idemKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "recipientId": "3",
                                  "amountPaise": 50000,
                                  "note": "Lunch split",
                                  "type": "P2P",
                                  "pin": "1234"
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("App PIN is not set. Please set your App PIN before sending money."));

        // Configure sender's App PIN and enforce PIN check on transfers
        sender.setPinHash(new org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder().encode("5678"));

        mockMvc.perform(post("/api/v1/transfers")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
                        .header("Idempotency-Key", idemKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "recipientId": "3",
                                  "amountPaise": 50000,
                                  "note": "Lunch split",
                                  "type": "P2P",
                                  "pin": "9999"
                                }
                                """))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/v1/transfers")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
                        .header("Idempotency-Key", idemKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "recipientId": "3",
                                  "amountPaise": 50000,
                                  "note": "Lunch split",
                                  "type": "P2P"
                                }
                                """))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/v1/transfers")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
                        .header("Idempotency-Key", "33333333-3333-3333-3333-333333333333")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "recipientId": "3",
                                  "amountPaise": 50000,
                                  "note": "Lunch split",
                                  "type": "P2P",
                                  "pin": "5678"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.isIdempotentReplay").value(false))
                .andExpect(jsonPath("$.transaction.status").value("COMPLETED"))
                .andExpect(jsonPath("$.transaction.journalId").value("JE-200010"))
                .andExpect(jsonPath("$.transaction.counterpartyName").value("Merchant Test"));

        // High-value first-time transfer > INR 10,000 triggers UNDER_REVIEW hold
        when(fraudCaseRepository.saveAndFlush(any(FraudCase.class))).thenAnswer(inv -> inv.getArgument(0));
        mockMvc.perform(post("/api/v1/transfers")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
                        .header("Idempotency-Key", "22222222-2222-2222-2222-222222222222")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "recipientId": "3",
                                  "amountPaise": 1500000,
                                  "note": "High value",
                                  "type": "P2P",
                                  "pin": "5678"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.transaction.status").value("UNDER_REVIEW"));
    }

    @Test
    void statementPaginationAndDownloadEndpointsWork() throws Exception {
        AppUser user = new AppUser();
        user.setId(2L);
        user.setKeycloakUserId("cust-sub-2");
        user.setUsername("customer_test");
        user.setName("Customer Test");
        user.setStatus("ACTIVE");

        Account wallet = new Account();
        wallet.setId(20L);
        wallet.setAccountNo("AC10002");
        wallet.setOwnerType("USER");
        wallet.setOwnerId(2L);
        wallet.setType("USER_WALLET");
        wallet.setName("Customer Test");
        wallet.setCurrency("INR");
        wallet.setNormalSide("CREDIT");
        wallet.setStatus("ACTIVE");

        when(appUserRepository.findByKeycloakUserId("cust-sub-2")).thenReturn(Optional.of(user));
        when(accountRepository.findByOwnerTypeAndOwnerIdAndType("USER", 2L, "USER_WALLET"))
                .thenReturn(Optional.of(wallet));
        when(postingRepository.sumSignedBalanceBefore(eq(20L), any())).thenReturn(0L);
        when(postingRepository.summarizePeriodActivity(eq(20L), any(), any())).thenReturn(null);

        Posting p = Posting.of(801L, 20L, "CREDIT", 100_000L);
        p.setId(501L);
        JournalEntry je = new JournalEntry();
        je.setId(801L);
        je.setJournalNo(200010L);
        je.setType("TOPUP");
        je.setReferenceId("order_1");
        je.setPostedAt(Instant.parse("2026-12-05T10:00:00Z"));

        when(postingRepository.findStatementPostingsDesc(eq(20L), any(), any(), eq(""), eq(""), any()))
                .thenReturn(new PageImpl<>(List.of(p), PageRequest.of(0, 5), 1));
        when(postingRepository.findAllStatementPostingsAsc(eq(20L), any(), any())).thenReturn(List.of(p));
        when(journalEntryRepository.findAllById(any())).thenReturn(List.of(je));
        when(transferRepository.findByJournalIdIn(any())).thenReturn(List.of());
        when(postingRepository.findByJournalIdInOrderByIdAsc(any())).thenReturn(List.of(p));
        when(accountRepository.findAllById(any())).thenReturn(List.of(wallet));
        when(postingRepository.sumSignedBalanceUpTo(eq(20L), any(), eq(501L))).thenReturn(100_000L);
        when(statementRequestRepository.saveAndFlush(any(StatementRequest.class))).thenAnswer(inv -> {
            StatementRequest req = inv.getArgument(0);
            if (req.getId() == null) {
                req.setId(77L);
            }
            return req;
        });

        String customerToken = mintAccessToken(
                CUSTOMER_KEY, CUSTOMER_ISSUER, "cust-sub-2", "customer_test",
                List.of(API_AUDIENCE), List.of("CUSTOMER"), Instant.now().plusSeconds(300)
        );
        String staffToken = mintAccessToken(
                STAFF_KEY, STAFF_ISSUER, "staff-sub-1", "admin_test",
                List.of(API_AUDIENCE), List.of("PLATFORM_ADMIN"), Instant.now().plusSeconds(300)
        );

        // Staff realm tokens cannot access customer statement endpoints
        mockMvc.perform(get("/api/v1/statements/entries")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + staffToken))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/v1/statements/entries")
                        .param("from", "2026-12-01")
                        .param("to", "2026-12-09")
                        .param("page", "0")
                        .param("size", "5")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.summary.accountNo").value("AC10002"))
                .andExpect(jsonPath("$.entries.page").value(0))
                .andExpect(jsonPath("$.entries.totalElements").value(1))
                .andExpect(jsonPath("$.entries.items[0].balanceAfterPaise").value(100000));

        mockMvc.perform(post("/api/v1/statements")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "periodFrom": "2026-12-01",
                                  "periodTo": "2026-12-09",
                                  "format": "PDF"
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("READY"))
                .andExpect(jsonPath("$.downloadUrl").value("/api/v1/statements/77/download"));

        mockMvc.perform(get("/api/v1/statements/download")
                        .param("from", "2026-12-01")
                        .param("to", "2026-12-09")
                        .param("format", "CSV")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION, org.hamcrest.Matchers.containsString(".csv")))
                .andExpect(header().exists("X-Checksum-SHA256"));
    }

    @Test
    void setChangeAndForgotPinWorkflowsEnforceAuthAndEmailOtpValidation() throws Exception {
        AppUser user = new AppUser();
        user.setId(2L);
        user.setKeycloakUserId("cust-sub-2");
        user.setUsername("customer_test");
        user.setName("Customer Test");
        user.setEmail("customer_test@payledger.local");
        user.setTierCode("BASIC");
        user.setKycStatus("NOT_STARTED");
        user.setStatus("ACTIVE");
        user.setRealmName("payledger-customer");
        user.setRole("CUSTOMER");

        Account wallet = new Account();
        wallet.setId(22L);
        wallet.setAccountNo("AC10002");
        wallet.setOwnerType("USER");
        wallet.setOwnerId(2L);
        wallet.setType("USER_WALLET");
        wallet.setName("Customer Test");
        wallet.setCurrency("INR");
        wallet.setStatus("ACTIVE");

        Tier basicTier = new Tier();
        basicTier.setCode("BASIC");
        basicTier.setName("Basic");
        basicTier.setBalanceCap(1_000_000L);
        basicTier.setMonthlyLoadLimit(1_000_000L);
        basicTier.setP2pDailyLimit(0L);
        basicTier.setTxnCountDaily(10);
        basicTier.setP2pAllowed(false);

        when(appUserRepository.findByKeycloakUserId("cust-sub-2")).thenReturn(Optional.of(user));
        when(appUserRepository.saveAndFlush(any(AppUser.class))).thenAnswer(inv -> inv.getArgument(0));
        when(accountRepository.findByOwnerTypeAndOwnerIdAndType("USER", 2L, "USER_WALLET"))
                .thenReturn(Optional.of(wallet));
        when(tierRepository.findById("BASIC")).thenReturn(Optional.of(basicTier));
        when(balanceSnapshotRepository.findBalanceByAccountId(22L)).thenReturn(0L);
        when(holdRepository.sumActiveHeldAmountByAccountId(eq(22L), any())).thenReturn(0L);
        when(journalEntryRepository.sumTopupsSince(eq(22L), any())).thenReturn(0L);
        when(transferRepository.sumP2pSentSince(eq(22L), any())).thenReturn(0L);
        when(journalEntryRepository.countTxnsSince(eq(22L), any())).thenReturn(0L);

        when(javaMailSender.createMimeMessage())
                .thenReturn(new jakarta.mail.internet.MimeMessage(jakarta.mail.Session.getInstance(new java.util.Properties())));
        when(pinOtpChallengeRepository.findByUserIdAndPurposeAndConsumedAtIsNull(eq(2L), any()))
                .thenReturn(List.of());
        java.util.concurrent.atomic.AtomicReference<com.bridgelabz.payledger.entity.PinOtpChallenge> latestChallenge =
                new java.util.concurrent.atomic.AtomicReference<>();
        when(pinOtpChallengeRepository.save(any(com.bridgelabz.payledger.entity.PinOtpChallenge.class)))
                .thenAnswer(inv -> {
                    com.bridgelabz.payledger.entity.PinOtpChallenge saved = inv.getArgument(0);
                    latestChallenge.set(saved);
                    return saved;
                });
        when(pinOtpChallengeRepository.findTopByUserIdAndPurposeAndConsumedAtIsNullOrderByIdDesc(eq(2L), any()))
                .thenAnswer(inv -> Optional.ofNullable(latestChallenge.get()));

        String customerToken = mintAccessToken(
                CUSTOMER_KEY, CUSTOMER_ISSUER, "cust-sub-2", "customer_test",
                List.of(API_AUDIENCE), List.of("CUSTOMER"), Instant.now().plusSeconds(300)
        );

        // Unauthenticated requests are rejected with 401
        mockMvc.perform(get("/api/v1/wallet/pin")).andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/v1/wallet/pin/forgot/send-otp")).andExpect(status().isUnauthorized());

        // Set initial PIN
        mockMvc.perform(post("/api/v1/wallet/pin")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "pin": "1234" }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.walletId").value("AC10002"));

        // Mismatched email rejected on Change PIN OTP request
        mockMvc.perform(post("/api/v1/wallet/pin/change/send-otp")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "email": "wrong@payledger.local" }
                                """))
                .andExpect(status().isBadRequest());

        // Valid Change PIN OTP email dispatch
        mockMvc.perform(post("/api/v1/wallet/pin/change/send-otp")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "email": "customer_test@payledger.local" }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.purpose").value("CHANGE_PIN"))
                .andExpect(jsonPath("$.maskedEmail").value("cu***@payledger.local"));

        // Extract dispatched OTP from MimeMessage subject and change PIN
        jakarta.mail.internet.MimeMessage[] sentMessages = {null};
        org.mockito.Mockito.verify(javaMailSender, times(1))
                .send(org.mockito.ArgumentMatchers.argThat((jakarta.mail.internet.MimeMessage msg) -> {
                    sentMessages[0] = msg;
                    return true;
                }));
        String changeOtp = sentMessages[0].getSubject().replaceAll("\\D", "");

        mockMvc.perform(post("/api/v1/wallet/pin/change")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "currentPin": "1234",
                                  "newPin": "5678",
                                  "otp": "%s",
                                  "email": "customer_test@payledger.local"
                                }
                                """.formatted(changeOtp)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.walletId").value("AC10002"));

        // Forgot PIN flow
        mockMvc.perform(post("/api/v1/wallet/pin/forgot/send-otp")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "email": "customer_test@payledger.local" }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.purpose").value("FORGOT_PIN"));

        org.mockito.Mockito.verify(javaMailSender, times(2))
                .send(org.mockito.ArgumentMatchers.argThat((jakarta.mail.internet.MimeMessage msg) -> {
                    sentMessages[0] = msg;
                    return true;
                }));
        String forgotOtp = sentMessages[0].getSubject().replaceAll("\\D", "");

        mockMvc.perform(post("/api/v1/wallet/pin/verify-otp")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "purpose": "FORGOT_PIN",
                                  "otp": "%s",
                                  "email": "customer_test@payledger.local"
                                }
                                """.formatted(forgotOtp)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.verified").value(true));

        mockMvc.perform(post("/api/v1/wallet/pin/forgot")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "newPin": "9090",
                                  "otp": "%s",
                                  "email": "customer_test@payledger.local"
                                }
                                """.formatted(forgotOtp)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.walletId").value("AC10002"));
    }

    private static RSAKey generateRsaKey(String keyId) {
        try {
            return new RSAKeyGenerator(2048).keyID(keyId).generate();
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to generate RSA test key", ex);
        }
    }

    private static String mintAccessToken(
            RSAKey signingKey,
            String issuer,
            String subject,
            String username,
            List<String> audiences,
            List<String> realmRoles,
            Instant expiresAt
    ) throws Exception {
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .issuer(issuer)
                .subject(subject)
                .audience(audiences)
                .issueTime(Date.from(Instant.now().minusSeconds(5)))
                .expirationTime(Date.from(expiresAt))
                .claim("typ", "Bearer")
                .claim("preferred_username", username)
                .claim("email", username + "@payledger.local")
                .claim("scope", "openid profile email")
                .claim("realm_access", Map.of("roles", realmRoles))
                .build();

        return sign(signingKey, claims);
    }

    private static String mintIdToken(
            RSAKey signingKey,
            String issuer,
            String subject,
            String username,
            List<String> audiences,
            List<String> realmRoles,
            Instant expiresAt
    ) throws Exception {
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .issuer(issuer)
                .subject(subject)
                .audience(audiences)
                .issueTime(Date.from(Instant.now().minusSeconds(5)))
                .expirationTime(Date.from(expiresAt))
                .claim("typ", "ID")
                .claim("at_hash", "dummy-at-hash")
                .claim("preferred_username", username)
                .claim("realm_access", Map.of("roles", realmRoles))
                .build();

        return sign(signingKey, claims);
    }

    private static String sign(RSAKey signingKey, JWTClaimsSet claims) throws Exception {
        JWSHeader header = new JWSHeader.Builder(JWSAlgorithm.RS256)
                .type(JOSEObjectType.JWT)
                .keyID(signingKey.getKeyID())
                .build();
        SignedJWT jwt = new SignedJWT(header, claims);
        jwt.sign(new RSASSASigner(signingKey));
        return jwt.serialize();
    }
}
