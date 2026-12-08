package com.bridgelabz.payledger.payment.service;

import com.bridgelabz.payledger.ledger.LedgerDtos.JournalEntrySummaryDto;
import com.bridgelabz.payledger.ledger.service.LedgerService;
import com.bridgelabz.payledger.payment.PaymentDtos.CreateOrderRequest;
import com.bridgelabz.payledger.payment.PaymentDtos.CreateOrderResponse;
import com.bridgelabz.payledger.payment.PaymentDtos.TopupRequest;
import com.bridgelabz.payledger.payment.PaymentDtos.TopupResponse;
import com.bridgelabz.payledger.payment.PaymentDtos.WebhookResponse;
import com.bridgelabz.payledger.payment.RazorpayGatewayClient;
import com.bridgelabz.payledger.payment.repository.PaymentRepository;
import com.bridgelabz.payledger.payment.repository.PaymentRepository.JournalIds;
import com.bridgelabz.payledger.user.AppUser;
import com.bridgelabz.payledger.user.AppUserRepository;
import com.bridgelabz.payledger.wallet.WalletDtos.WalletLimitsDto;
import com.bridgelabz.payledger.wallet.WalletDtos.WalletSummaryDto;
import com.bridgelabz.payledger.wallet.service.WalletService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.web.server.ResponseStatusException;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PaymentServiceImplTest {

    private static final String SECRET = "test-webhook-secret";

    @Mock
    private AppUserRepository appUserRepository;

    @Mock
    private LedgerService ledgerService;

    @Mock
    private WalletService walletService;

    @Mock
    private PaymentRepository paymentRepository;

    private PaymentServiceImpl paymentService;

    @BeforeEach
    void setUp() {
        paymentService = new PaymentServiceImpl(
                appUserRepository, ledgerService, walletService, paymentRepository,
                new RazorpayGatewayClient("", ""), SECRET);
    }

    @Test
    void verifyHmacSha256_acceptsValidSignatureAndRejectsTamperedPayload() throws Exception {
        String payload = "{\"event_id\":\"evt_PL001\",\"event\":\"payment.captured\"}";
        String validSig = sign(payload, SECRET);

        assertThat(PaymentServiceImpl.verifyHmacSha256(payload, validSig, SECRET)).isTrue();
        assertThat(PaymentServiceImpl.verifyHmacSha256(payload + " ", validSig, SECRET)).isFalse();
        assertThat(PaymentServiceImpl.verifyHmacSha256(payload, "deadbeef", SECRET)).isFalse();
    }

    @Test
    void topupWallet_postsJournalAndReturnsUpdatedSummary() {
        AppUser user = new AppUser();
        user.setId(7L);
        user.setName("Ravi Kumar");
        user.setEmail("ravi@payledger.in");

        TestingAuthenticationToken auth = new TestingAuthenticationToken("ravi@payledger.in", null, "ROLE_CUSTOMER");
        WalletSummaryDto before = summaryWith(0L, 0L, 1_000_000L, 1_000_000L);
        WalletSummaryDto after = summaryWith(100_000L, 100_000L, 1_000_000L, 1_000_000L);

        when(appUserRepository.findByEmailIgnoreCase("ravi@payledger.in")).thenReturn(Optional.of(user));
        when(ledgerService.ensureUserWalletAccount(7L, "Ravi Kumar")).thenReturn("AC10007");
        when(walletService.getWalletSummary(auth)).thenReturn(before, after);
        when(paymentRepository.findAccountIdByAccountNo("AC10007")).thenReturn(10L);
        when(paymentRepository.findAccountIdByAccountNo("PLT-1200")).thenReturn(2L);
        when(paymentRepository.insertPaymentIntent(eq(7L), eq(10L), eq(100_000L), eq("RAZORPAY"), anyString(), any()))
                .thenReturn(50L);
        when(paymentRepository.postTopupJournal(50L, 2L, 10L, 100_000L, "gateway-webhook"))
                .thenReturn(new JournalIds(88L, 200001L));
        when(ledgerService.getJournal("JE-200001", auth))
                .thenReturn(new JournalEntrySummaryDto("JE-200001", "TOPUP", "50", "2026-12-03T05:00:00Z", null, List.of()));

        TopupResponse response = paymentService.topupWallet(new TopupRequest(100_000L, "order_1", "pay_1", null), auth);

        assertThat(response.summary().availableBalancePaise()).isEqualTo(100_000L);
        assertThat(response.transaction().journalId()).isEqualTo("JE-200001");
        assertThat(response.transaction().status()).isEqualTo("COMPLETED");
        verify(paymentRepository).markIntentCaptured(50L, "pay_1", 88L);
    }

    @Test
    void topupWallet_throwsUnprocessableEntity_whenMonthlyLimitExceeded() {
        AppUser user = new AppUser();
        user.setId(7L);
        user.setName("Ravi Kumar");
        user.setEmail("ravi@payledger.in");

        TestingAuthenticationToken auth = new TestingAuthenticationToken("ravi@payledger.in", null, "ROLE_CUSTOMER");
        WalletSummaryDto before = summaryWith(0L, 950_000L, 1_000_000L, 1_000_000L);

        when(appUserRepository.findByEmailIgnoreCase("ravi@payledger.in")).thenReturn(Optional.of(user));
        when(ledgerService.ensureUserWalletAccount(7L, "Ravi Kumar")).thenReturn("AC10007");
        when(walletService.getWalletSummary(auth)).thenReturn(before);

        assertThatThrownBy(() -> paymentService.topupWallet(new TopupRequest(100_000L, null, null, null), auth))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode())
                        .isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY));
    }

    @Test
    void createTopupOrder_createsSimulatorOrder_whenGatewayNotConfigured() {
        AppUser user = new AppUser();
        user.setId(7L);
        user.setName("Ravi Kumar");
        user.setEmail("ravi@payledger.in");

        TestingAuthenticationToken auth = new TestingAuthenticationToken("ravi@payledger.in", null, "ROLE_CUSTOMER");
        WalletSummaryDto before = summaryWith(0L, 0L, 1_000_000L, 1_000_000L);

        when(appUserRepository.findByEmailIgnoreCase("ravi@payledger.in")).thenReturn(Optional.of(user));
        when(ledgerService.ensureUserWalletAccount(7L, "Ravi Kumar")).thenReturn("AC10007");
        when(walletService.getWalletSummary(auth)).thenReturn(before);
        when(paymentRepository.findAccountIdByAccountNo("AC10007")).thenReturn(10L);

        CreateOrderResponse res = paymentService.createTopupOrder(new CreateOrderRequest(100_000L), auth);

        assertThat(res.liveGateway()).isFalse();
        assertThat(res.orderId()).startsWith("order_PL");
        assertThat(res.amountPaise()).isEqualTo(100_000L);
        assertThat(res.currency()).isEqualTo("INR");
    }

    @Test
    void topupWallet_rejectsInvalidSignature_whenLiveGatewayConfigured() throws Exception {
        PaymentServiceImpl liveService = new PaymentServiceImpl(
                appUserRepository, ledgerService, walletService, paymentRepository,
                new RazorpayGatewayClient("rzp_test_key", "live_secret"), SECRET);

        AppUser user = new AppUser();
        user.setId(7L);
        user.setName("Ravi Kumar");
        user.setEmail("ravi@payledger.in");

        TestingAuthenticationToken auth = new TestingAuthenticationToken("ravi@payledger.in", null, "ROLE_CUSTOMER");
        when(appUserRepository.findByEmailIgnoreCase("ravi@payledger.in")).thenReturn(Optional.of(user));
        when(ledgerService.ensureUserWalletAccount(7L, "Ravi Kumar")).thenReturn("AC10007");

        assertThatThrownBy(() -> liveService.topupWallet(
                new TopupRequest(100_000L, "order_live1", "pay_live1", "bad_sig"), auth))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode())
                        .isEqualTo(HttpStatus.UNAUTHORIZED));

        String validSig = sign("order_live1|pay_live1", "live_secret");
        assertThat(new RazorpayGatewayClient("rzp_test_key", "live_secret")
                .verifyCheckoutSignature("order_live1", "pay_live1", validSig)).isTrue();
    }

    @Test
    void handleRazorpayWebhook_ignoresDuplicateEventId() throws Exception {
        String body = "{\"event_id\":\"evt_dup\",\"event\":\"payment.captured\"}";
        String sig = sign(body, SECRET);
        when(paymentRepository.existsWebhookEvent("RAZORPAY", "evt_dup")).thenReturn(true);

        WebhookResponse res = paymentService.handleRazorpayWebhook(body, sig);

        assertThat(res.status()).isEqualTo("DUPLICATE_IGNORED");
        assertThat(res.eventId()).isEqualTo("evt_dup");
    }

    private WalletSummaryDto summaryWith(long balance, long monthlyLoaded, long monthlyLimit, long cap) {
        return new WalletSummaryDto(
                "AC10007", "2100", "Ravi Kumar", "98•••••288", "INR",
                "BASIC", "Basic (min KYC)", "ACTIVE", "NOT_STARTED",
                balance, balance, 0L,
                new WalletLimitsDto(cap, monthlyLimit, monthlyLoaded, 0L, 0L, 10, 0, false),
                "2026-12-03T05:00:00Z"
        );
    }

    private String sign(String payload, String secret) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        return HexFormat.of().formatHex(mac.doFinal(payload.getBytes(StandardCharsets.UTF_8)));
    }
}
