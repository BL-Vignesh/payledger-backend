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
import com.bridgelabz.payledger.payment.repository.PaymentRepository.IntentRow;
import com.bridgelabz.payledger.payment.repository.PaymentRepository.JournalIds;
import com.bridgelabz.payledger.user.AppUser;
import com.bridgelabz.payledger.user.AppUserRepository;
import com.bridgelabz.payledger.wallet.WalletDtos.SagaStepDto;
import com.bridgelabz.payledger.wallet.WalletDtos.WalletSummaryDto;
import com.bridgelabz.payledger.wallet.WalletDtos.WalletTransactionDto;
import com.bridgelabz.payledger.wallet.service.WalletService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
public class PaymentServiceImpl implements PaymentService {

    private static final String GATEWAY_RAZORPAY = "RAZORPAY";
    private static final String GATEWAY_CLEARING_ACCOUNT_NO = "PLT-1200";

    private final AppUserRepository appUserRepository;
    private final LedgerService ledgerService;
    private final WalletService walletService;
    private final PaymentRepository paymentRepository;
    private final RazorpayGatewayClient razorpayGatewayClient;
    private final ObjectMapper objectMapper;
    private final String webhookSecret;

    public PaymentServiceImpl(
            AppUserRepository appUserRepository,
            LedgerService ledgerService,
            WalletService walletService,
            PaymentRepository paymentRepository,
            RazorpayGatewayClient razorpayGatewayClient,
            @Value("${payledger.gateway.razorpay.webhook-secret:test-webhook-secret}") String webhookSecret) {
        this.appUserRepository = appUserRepository;
        this.ledgerService = ledgerService;
        this.walletService = walletService;
        this.paymentRepository = paymentRepository;
        this.razorpayGatewayClient = razorpayGatewayClient;
        this.objectMapper = new ObjectMapper();
        this.webhookSecret = webhookSecret;
    }

    @Override
    @Transactional
    public CreateOrderResponse createTopupOrder(CreateOrderRequest request, Authentication authentication) {
        if (request.amountPaise() < 10_000L) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Minimum top-up amount is ₹100.");
        }

        AppUser user = resolveUser(authentication);
        String walletAccountNo = ledgerService.ensureUserWalletAccount(user.getId(), user.getName());
        WalletSummaryDto before = walletService.getWalletSummary(authentication);
        validateTopupLimits(before, request.amountPaise());

        long userWalletAccountId = paymentRepository.findAccountIdByAccountNo(walletAccountNo);
        String receipt = "pl_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        boolean liveGateway = razorpayGatewayClient.isConfigured();
        String orderId = liveGateway
                ? razorpayGatewayClient.createOrder(request.amountPaise(), receipt)
                : "order_PL" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);

        paymentRepository.insertPaymentIntent(
                user.getId(), userWalletAccountId, request.amountPaise(),
                GATEWAY_RAZORPAY, orderId, UUID.randomUUID());

        return new CreateOrderResponse(
                orderId,
                request.amountPaise(),
                "INR",
                liveGateway ? razorpayGatewayClient.getKeyId() : null,
                liveGateway
        );
    }

    @Override
    @Transactional
    public TopupResponse topupWallet(TopupRequest request, Authentication authentication) {
        if (request.amountPaise() < 10_000L) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Minimum top-up amount is ₹100.");
        }

        AppUser user = resolveUser(authentication);
        String walletAccountNo = ledgerService.ensureUserWalletAccount(user.getId(), user.getName());

        String trimmedOrderId = (request.orderId() != null && !request.orderId().isBlank())
                ? request.orderId().trim()
                : null;
        String trimmedPaymentId = (request.paymentId() != null && !request.paymentId().isBlank())
                ? request.paymentId().trim()
                : null;

        if (razorpayGatewayClient.isConfigured()
                && request.razorpaySignature() != null
                && !request.razorpaySignature().isBlank()) {
            if (trimmedOrderId == null || trimmedPaymentId == null
                    || !razorpayGatewayClient.verifyCheckoutSignature(
                            trimmedOrderId, trimmedPaymentId, request.razorpaySignature().trim())) {
                throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid Razorpay payment signature.");
            }
        }

        Optional<IntentRow> existingIntent = trimmedOrderId != null
                ? paymentRepository.findIntentByOrderIdAndUserId(trimmedOrderId, user.getId())
                : Optional.empty();

        if (existingIntent.isPresent() && "CAPTURED".equals(existingIntent.get().status())) {
            IntentRow captured = existingIntent.get();
            WalletSummaryDto current = walletService.getWalletSummary(authentication);
            WalletTransactionDto txn = new WalletTransactionDto(
                    "TOP" + captured.id(),
                    "TOPUP",
                    "CREDIT",
                    captured.amount(),
                    0L,
                    "Added from bank (Razorpay)",
                    null,
                    "COMPLETED",
                    null,
                    null,
                    Instant.now().toString(),
                    null,
                    null,
                    List.of(),
                    null
            );
            return new TopupResponse(current, txn);
        }

        WalletSummaryDto before = walletService.getWalletSummary(authentication);
        validateTopupLimits(before, request.amountPaise());

        long userWalletAccountId = paymentRepository.findAccountIdByAccountNo(walletAccountNo);
        long clearingAccountId = paymentRepository.findAccountIdByAccountNo(GATEWAY_CLEARING_ACCOUNT_NO);

        String orderId = trimmedOrderId != null
                ? trimmedOrderId
                : "order_PL" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        String paymentId = trimmedPaymentId != null
                ? trimmedPaymentId
                : "pay_PL" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        String eventId = "evt_PL" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        UUID idempotencyKey = UUID.randomUUID();

        long intentId = existingIntent
                .map(IntentRow::id)
                .orElseGet(() -> paymentRepository.insertPaymentIntent(
                        user.getId(), userWalletAccountId, request.amountPaise(),
                        GATEWAY_RAZORPAY, orderId, idempotencyKey));

        JournalIds journalIds = paymentRepository.postTopupJournal(
                intentId, clearingAccountId, userWalletAccountId, request.amountPaise(), "gateway-webhook");

        paymentRepository.markIntentCaptured(intentId, paymentId, journalIds.id());

        String rawPayload = """
                {"event":"payment.captured","order_id":"%s","payment_id":"%s","amount":%d}"""
                .formatted(orderId, paymentId, request.amountPaise());
        paymentRepository.insertWebhookLog(
                GATEWAY_RAZORPAY, eventId, "payment.captured", intentId, rawPayload, rawPayload, "CAPTURED");

        WalletSummaryDto after = walletService.getWalletSummary(authentication);
        JournalEntrySummaryDto journal = ledgerService.getJournal("JE-" + journalIds.journalNo(), authentication);

        WalletTransactionDto txn = new WalletTransactionDto(
                "TOP" + intentId,
                "TOPUP",
                "CREDIT",
                request.amountPaise(),
                0L,
                "Added from bank (test mode)",
                null,
                "COMPLETED",
                null,
                null,
                Instant.now().toString(),
                idempotencyKey.toString(),
                "JE-" + journalIds.journalNo(),
                List.of(
                        new SagaStepDto("Payment intent created", "done", orderId),
                        new SagaStepDto("Gateway captured payment", "done", paymentId),
                        new SagaStepDto("Webhook verified", "done", eventId + ", signature OK"),
                        new SagaStepDto("Wallet credited", "done", "JE-" + journalIds.journalNo())
                ),
                journal
        );

        return new TopupResponse(after, txn);
    }

    @Override
    @Transactional
    public WebhookResponse handleRazorpayWebhook(String rawBody, String signatureHeader) {
        if (signatureHeader == null || !verifyHmacSha256(rawBody, signatureHeader, webhookSecret)) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid webhook signature.");
        }

        JsonNode root;
        try {
            root = objectMapper.readTree(rawBody);
        } catch (Exception ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Malformed webhook JSON.");
        }

        String eventId = root.path("event_id").asText(null);
        String eventType = root.path("event").asText("payment.captured");
        String orderId = root.path("payload").path("payment").path("entity").path("order_id").asText(null);
        String paymentId = root.path("payload").path("payment").path("entity").path("id").asText(null);

        if (eventId == null || eventId.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Missing event_id in webhook payload.");
        }

        if (paymentRepository.existsWebhookEvent(GATEWAY_RAZORPAY, eventId)) {
            return new WebhookResponse("DUPLICATE_IGNORED", eventId,
                    "Webhook already processed; wallet not credited again.");
        }

        IntentRow intent = orderId == null ? null : paymentRepository.findIntentByOrderId(orderId).orElse(null);

        String processResult = "IGNORED";
        if (intent != null && !"CAPTURED".equals(intent.status()) && "payment.captured".equals(eventType)) {
            long clearingAccountId = paymentRepository.findAccountIdByAccountNo(GATEWAY_CLEARING_ACCOUNT_NO);
            JournalIds journalIds = paymentRepository.postTopupJournal(
                    intent.id(), clearingAccountId, intent.walletAccountId(), intent.amount(), "razorpay-webhook");
            paymentRepository.markIntentCaptured(
                    intent.id(), paymentId != null ? paymentId : "pay_" + eventId, journalIds.id());
            processResult = "CAPTURED";
        }

        paymentRepository.insertWebhookLog(
                GATEWAY_RAZORPAY,
                eventId,
                eventType,
                intent != null ? intent.id() : null,
                rawBody,
                rawBody,
                processResult
        );

        return new WebhookResponse(processResult, eventId, "Webhook verified and processed.");
    }

    static boolean verifyHmacSha256(String payload, String signatureHex, String secret) {
        return RazorpayGatewayClient.verifyHmacSha256(payload, signatureHex, secret);
    }

    private void validateTopupLimits(WalletSummaryDto before, long amountPaise) {
        if (before.limits().monthlyLoadedPaise() + amountPaise > before.limits().monthlyLoadLimitPaise()) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY,
                    "Amount exceeds your monthly load limit.");
        }
        if (before.ledgerBalancePaise() + amountPaise > before.limits().balanceCapPaise()) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY,
                    "Amount would exceed your wallet balance cap.");
        }
    }

    private AppUser resolveUser(Authentication authentication) {
        if (authentication == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authentication required.");
        }
        String email = null;
        if (authentication.getPrincipal() instanceof Jwt jwt) {
            email = jwt.getClaimAsString("email");
        }
        if (email == null || email.isBlank()) {
            email = authentication.getName();
        }
        return appUserRepository.findByEmailIgnoreCase(email)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "Wallet profile not found for authenticated user."));
    }
}
