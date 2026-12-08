package com.bridgelabz.payledger.service;

import com.bridgelabz.payledger.dto.CreateRazorpayOrderRequest;
import com.bridgelabz.payledger.dto.FailRazorpayPaymentRequest;
import com.bridgelabz.payledger.dto.RazorpayOrderResponse;
import com.bridgelabz.payledger.dto.RazorpayWebhookResponse;
import com.bridgelabz.payledger.dto.VerifyRazorpayPaymentRequest;
import com.bridgelabz.payledger.dto.VerifyRazorpayPaymentResponse;
import com.bridgelabz.payledger.dto.WalletSummaryResponse;
import com.bridgelabz.payledger.dto.WalletTopupRequest;
import com.bridgelabz.payledger.dto.WalletTopupResponse;
import com.bridgelabz.payledger.dto.WalletTransactionResponse;
import com.bridgelabz.payledger.entity.Account;
import com.bridgelabz.payledger.entity.AppUser;
import com.bridgelabz.payledger.entity.GatewayWebhookLog;
import com.bridgelabz.payledger.entity.JournalEntry;
import com.bridgelabz.payledger.entity.PaymentIntent;
import com.bridgelabz.payledger.entity.Posting;
import com.bridgelabz.payledger.entity.SagaStepLog;
import com.bridgelabz.payledger.entity.Tier;
import com.bridgelabz.payledger.entity.Transfer;
import com.bridgelabz.payledger.exception.UserNotFoundException;
import com.bridgelabz.payledger.repository.AccountRepository;
import com.bridgelabz.payledger.repository.AppUserRepository;
import com.bridgelabz.payledger.repository.BalanceSnapshotRepository;
import com.bridgelabz.payledger.repository.GatewayWebhookLogRepository;
import com.bridgelabz.payledger.repository.HoldRepository;
import com.bridgelabz.payledger.repository.JournalEntryRepository;
import com.bridgelabz.payledger.repository.PaymentIntentRepository;
import com.bridgelabz.payledger.repository.PostingRepository;
import com.bridgelabz.payledger.repository.SagaStepLogRepository;
import com.bridgelabz.payledger.repository.TierRepository;
import com.bridgelabz.payledger.repository.TransferRepository;
import com.bridgelabz.payledger.security.CurrentUser;
import com.bridgelabz.payledger.security.KeycloakRealm;
import com.bridgelabz.payledger.security.KeycloakSecurityProperties;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Coordinates user wallet lookups, ledger transaction feeds, KYC/PIN updates,
 * Razorpay Test Mode order creation, HMAC verification, and idempotent webhook auditing.
 */
@Service
public class WalletLedgerService {

    private static final String PLATFORM_CLEARING_ACCOUNT_NO = "PLT-1200";

    private final AppUserRepository appUserRepository;
    private final TierRepository tierRepository;
    private final AccountRepository accountRepository;
    private final BalanceSnapshotRepository balanceSnapshotRepository;
    private final JournalEntryRepository journalEntryRepository;
    private final PostingRepository postingRepository;
    private final PaymentIntentRepository paymentIntentRepository;
    private final GatewayWebhookLogRepository webhookLogRepository;
    private final HoldRepository holdRepository;
    private final TransferRepository transferRepository;
    private final SagaStepLogRepository sagaStepLogRepository;
    private final RazorpayGatewayService razorpayGatewayService;
    private final KeycloakSecurityProperties securityProperties;
    private final ObjectMapper objectMapper;

    public WalletLedgerService(
            AppUserRepository appUserRepository,
            TierRepository tierRepository,
            AccountRepository accountRepository,
            BalanceSnapshotRepository balanceSnapshotRepository,
            JournalEntryRepository journalEntryRepository,
            PostingRepository postingRepository,
            PaymentIntentRepository paymentIntentRepository,
            GatewayWebhookLogRepository webhookLogRepository,
            HoldRepository holdRepository,
            TransferRepository transferRepository,
            SagaStepLogRepository sagaStepLogRepository,
            RazorpayGatewayService razorpayGatewayService,
            KeycloakSecurityProperties securityProperties,
            ObjectMapper objectMapper
    ) {
        this.appUserRepository = appUserRepository;
        this.tierRepository = tierRepository;
        this.accountRepository = accountRepository;
        this.balanceSnapshotRepository = balanceSnapshotRepository;
        this.journalEntryRepository = journalEntryRepository;
        this.postingRepository = postingRepository;
        this.paymentIntentRepository = paymentIntentRepository;
        this.webhookLogRepository = webhookLogRepository;
        this.holdRepository = holdRepository;
        this.transferRepository = transferRepository;
        this.sagaStepLogRepository = sagaStepLogRepository;
        this.razorpayGatewayService = razorpayGatewayService;
        this.securityProperties = securityProperties;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public WalletSummaryResponse getWalletSummary(CurrentUser currentUser) {
        AppUser user = resolveAppUser(currentUser);
        Account wallet = getOrCreateUserWallet(user);
        return buildWalletSummary(user, wallet);
    }

    @Transactional
    public List<WalletTransactionResponse> getRecentTransactions(CurrentUser currentUser, int limit) {
        AppUser user = resolveAppUser(currentUser);
        Account wallet = getOrCreateUserWallet(user);
        int boundedLimit = Math.max(1, Math.min(limit, 50));

        List<JournalEntry> journals = journalEntryRepository.findRecentByAccountId(wallet.getId(), boundedLimit);
        List<Transfer> nonPostedTransfers = transferRepository.findRecentNonPostedByAccountId(wallet.getId(), boundedLimit);

        Set<Long> p2pJournalIds = new HashSet<>();
        for (JournalEntry journal : journals) {
            if ("P2P_TRANSFER".equals(journal.getType()) || "MERCHANT_PAYMENT".equals(journal.getType())) {
                p2pJournalIds.add(journal.getId());
            }
        }
        Map<Long, Transfer> linkedTransfersByJournalId = p2pJournalIds.isEmpty()
                ? Map.of()
                : transferRepository.findByJournalIdIn(p2pJournalIds).stream()
                        .filter(t -> t.getJournalId() != null)
                        .collect(Collectors.toMap(Transfer::getJournalId, Function.identity(), (left, right) -> left));

        Set<Long> allTransferIds = new HashSet<>();
        for (Transfer t : linkedTransfersByJournalId.values()) {
            allTransferIds.add(t.getId());
        }
        for (Transfer t : nonPostedTransfers) {
            allTransferIds.add(t.getId());
        }
        Map<Long, List<SagaStepLog>> stepLogsByTransferId = allTransferIds.isEmpty()
                ? Map.of()
                : sagaStepLogRepository.findByTransferIdInOrderByIdAsc(allTransferIds).stream()
                        .collect(Collectors.groupingBy(SagaStepLog::getTransferId));

        Set<Long> allJournalIds = journals.stream().map(JournalEntry::getId).collect(Collectors.toCollection(HashSet::new));
        Map<Long, List<Posting>> postingsByJournalId = allJournalIds.isEmpty()
                ? Map.of()
                : postingRepository.findByJournalIdInOrderByIdAsc(allJournalIds).stream()
                        .collect(Collectors.groupingBy(Posting::getJournalId));

        Set<Long> accountIds = new HashSet<>();
        accountIds.add(wallet.getId());
        for (Transfer t : linkedTransfersByJournalId.values()) {
            accountIds.add(t.getFromAccountId());
            accountIds.add(t.getToAccountId());
        }
        for (Transfer t : nonPostedTransfers) {
            accountIds.add(t.getFromAccountId());
            accountIds.add(t.getToAccountId());
        }
        for (List<Posting> journalPostings : postingsByJournalId.values()) {
            for (Posting posting : journalPostings) {
                accountIds.add(posting.getAccountId());
            }
        }
        Map<Long, Account> accountsById = new HashMap<>(accountRepository.findAllById(accountIds).stream()
                .collect(Collectors.toMap(Account::getId, Function.identity(), (left, right) -> left)));
        accountsById.putIfAbsent(wallet.getId(), wallet);

        List<WalletTransactionResponse> combined = new ArrayList<>(journals.size() + nonPostedTransfers.size());
        for (JournalEntry journal : journals) {
            List<Posting> journalPostings = postingsByJournalId.getOrDefault(journal.getId(), List.of());
            Transfer linkedTransfer = linkedTransfersByJournalId.get(journal.getId());
            if (linkedTransfer != null) {
                combined.add(TransactionViewMapper.toTransferTransactionResponse(
                        linkedTransfer,
                        wallet,
                        accountsById,
                        stepLogsByTransferId.getOrDefault(linkedTransfer.getId(), List.of()),
                        journal,
                        journalPostings
                ));
            } else {
                combined.add(TransactionViewMapper.toJournalTransactionResponse(
                        journal,
                        wallet,
                        journalPostings,
                        accountsById
                ));
            }
        }
        for (Transfer transfer : nonPostedTransfers) {
            combined.add(TransactionViewMapper.toTransferTransactionResponse(
                    transfer,
                    wallet,
                    accountsById,
                    stepLogsByTransferId.getOrDefault(transfer.getId(), List.of()),
                    null,
                    List.of()
            ));
        }

        combined.sort(Comparator.comparing(WalletTransactionResponse::createdAt).reversed());
        if (combined.size() > boundedLimit) {
            return new ArrayList<>(combined.subList(0, boundedLimit));
        }
        return combined;
    }

    @Transactional
    public WalletSummaryResponse upgradeKycToFull(CurrentUser currentUser) {
        AppUser user = resolveAppUser(currentUser);
        if (!"FULL".equals(user.getTierCode()) || !"APPROVED".equals(user.getKycStatus())) {
            user.setTierCode("FULL");
            user.setKycStatus("APPROVED");
            user = appUserRepository.saveAndFlush(user);
        }
        Account wallet = getOrCreateUserWallet(user);
        return buildWalletSummary(user, wallet);
    }

    @Transactional
    public WalletSummaryResponse setWalletPin(CurrentUser currentUser, String rawPin) {
        AppUser user = resolveAppUser(currentUser);
        user.setPinHash(sha256Hex(rawPin.trim()));
        user = appUserRepository.saveAndFlush(user);
        Account wallet = getOrCreateUserWallet(user);
        return buildWalletSummary(user, wallet);
    }

    @Transactional
    public WalletTopupResponse topupWallet(CurrentUser currentUser, WalletTopupRequest request) {
        AppUser user = resolveAppUser(currentUser);
        Account wallet = getOrCreateUserWallet(user);
        if (!"ACTIVE".equals(wallet.getStatus()) || !"ACTIVE".equals(user.getStatus())) {
            throw new IllegalStateException("Wallet account is not active");
        }

        String requestedOrderId = StringUtils.hasText(request.orderId()) ? request.orderId().trim() : null;
        String requestedPaymentId = StringUtils.hasText(request.paymentId()) ? request.paymentId().trim() : null;

        if (requestedOrderId != null) {
            Optional<PaymentIntent> byOrder = paymentIntentRepository.findByGatewayOrderId(requestedOrderId);
            if (byOrder.isPresent()) {
                PaymentIntent existing = byOrder.get();
                if (!existing.getUserId().equals(user.getId())) {
                    throw new IllegalArgumentException("Order does not belong to authenticated user");
                }
                if ("CAPTURED".equals(existing.getStatus())) {
                    JournalEntry journal = existing.getJournalId() != null
                            ? journalEntryRepository.findById(existing.getJournalId()).orElse(null)
                            : null;
                    return new WalletTopupResponse(
                            buildWalletSummary(user, wallet),
                            journal != null ? toTransactionResponse(journal, wallet) : null
                    );
                }
                String paymentId = requestedPaymentId != null ? requestedPaymentId : "pay_test_" + System.currentTimeMillis();
                CaptureResult captured = captureIntentToLedger(existing, paymentId, "USER", String.valueOf(user.getId()));
                return new WalletTopupResponse(
                        buildWalletSummary(user, wallet),
                        toTransactionResponse(captured.journal(), wallet)
                );
            }
        }

        if (requestedPaymentId != null) {
            Optional<PaymentIntent> byPayment = paymentIntentRepository.findByGatewayPaymentId(requestedPaymentId);
            if (byPayment.isPresent()) {
                PaymentIntent existing = byPayment.get();
                if (!existing.getUserId().equals(user.getId())) {
                    throw new IllegalArgumentException("Payment does not belong to authenticated user");
                }
                JournalEntry journal = existing.getJournalId() != null
                        ? journalEntryRepository.findById(existing.getJournalId()).orElse(null)
                        : null;
                return new WalletTopupResponse(
                        buildWalletSummary(user, wallet),
                        journal != null ? toTransactionResponse(journal, wallet) : null
                );
            }
        }

        long amountPaise = request.amountPaise();
        WalletSummaryResponse summaryBefore = buildWalletSummary(user, wallet);
        long remainingMonthly = Math.max(0L, summaryBefore.limits().monthlyLoadLimitPaise() - summaryBefore.limits().monthlyLoadedPaise());
        long remainingCap = Math.max(0L, summaryBefore.limits().balanceCapPaise() - summaryBefore.ledgerBalancePaise());
        if (amountPaise > remainingMonthly) {
            throw new IllegalArgumentException("Amount exceeds remaining monthly load limit");
        }
        if (amountPaise > remainingCap) {
            throw new IllegalArgumentException("Amount exceeds wallet balance cap");
        }

        String resolvedOrderId = requestedOrderId;
        if (resolvedOrderId == null) {
            String receipt = "pl_topup_" + user.getId() + "_" + System.currentTimeMillis();
            resolvedOrderId = razorpayGatewayService.createOrder(
                    amountPaise,
                    "INR",
                    receipt,
                    Map.of("userId", String.valueOf(user.getId()), "flow", "wallet_topup")
            ).orderId();
        }
        String resolvedPaymentId = requestedPaymentId != null ? requestedPaymentId : "pay_test_" + System.currentTimeMillis();

        PaymentIntent intent = new PaymentIntent();
        intent.setUserId(user.getId());
        intent.setWalletAccountId(wallet.getId());
        intent.setAmount(amountPaise);
        intent.setCurrency("INR");
        intent.setGateway("RAZORPAY");
        intent.setGatewayOrderId(resolvedOrderId);
        intent.setStatus("CREATED");
        intent.setIdempotencyKey(UUID.randomUUID());
        PaymentIntent savedIntent = paymentIntentRepository.saveAndFlush(intent);

        CaptureResult captured = captureIntentToLedger(savedIntent, resolvedPaymentId, "USER", String.valueOf(user.getId()));
        return new WalletTopupResponse(
                buildWalletSummary(user, wallet),
                toTransactionResponse(captured.journal(), wallet)
        );
    }

    @Transactional
    public RazorpayOrderResponse createRazorpayOrder(CurrentUser currentUser, CreateRazorpayOrderRequest request) {
        AppUser user = resolveAppUser(currentUser);
        Account wallet = getOrCreateUserWallet(user);
        if (!"ACTIVE".equals(wallet.getStatus()) || !"ACTIVE".equals(user.getStatus())) {
            throw new IllegalStateException("Wallet account is not active");
        }

        UUID idempotencyKey = request.idempotencyKey() != null ? request.idempotencyKey() : UUID.randomUUID();
        Optional<PaymentIntent> existingByKey = paymentIntentRepository.findByIdempotencyKey(idempotencyKey);
        if (existingByKey.isPresent()) {
            PaymentIntent existing = existingByKey.get();
            if (!existing.getUserId().equals(user.getId())) {
                throw new IllegalArgumentException("Idempotency key belongs to another user");
            }
            return toOrderResponse(existing, user);
        }

        long amountPaise = request.amountPaise();
        WalletSummaryResponse summary = buildWalletSummary(user, wallet);
        long remainingMonthly = Math.max(0L, summary.limits().monthlyLoadLimitPaise() - summary.limits().monthlyLoadedPaise());
        long remainingCap = Math.max(0L, summary.limits().balanceCapPaise() - summary.ledgerBalancePaise());
        if (amountPaise > remainingMonthly) {
            throw new IllegalArgumentException("Amount exceeds remaining monthly load limit");
        }
        if (amountPaise > remainingCap) {
            throw new IllegalArgumentException("Amount exceeds wallet balance cap");
        }

        String receipt = "pl_rcpt_" + user.getId() + "_" + System.currentTimeMillis();
        RazorpayGatewayService.RazorpayGatewayOrder order = razorpayGatewayService.createOrder(
                amountPaise,
                "INR",
                receipt,
                Map.of(
                        "userId", String.valueOf(user.getId()),
                        "walletAccountId", String.valueOf(wallet.getId()),
                        "username", user.getUsername() != null ? user.getUsername() : String.valueOf(user.getId())
                )
        );

        PaymentIntent intent = new PaymentIntent();
        intent.setUserId(user.getId());
        intent.setWalletAccountId(wallet.getId());
        intent.setAmount(amountPaise);
        intent.setCurrency("INR");
        intent.setGateway("RAZORPAY");
        intent.setGatewayOrderId(order.orderId());
        intent.setStatus("CREATED");
        intent.setIdempotencyKey(idempotencyKey);

        PaymentIntent saved = paymentIntentRepository.saveAndFlush(intent);
        return toOrderResponse(saved, user);
    }

    @Transactional
    public VerifyRazorpayPaymentResponse verifyAndCapturePayment(
            CurrentUser currentUser,
            VerifyRazorpayPaymentRequest request
    ) {
        AppUser user = resolveAppUser(currentUser);
        PaymentIntent intent = paymentIntentRepository.findByGatewayOrderId(request.razorpayOrderId().trim())
                .orElseThrow(() -> new IllegalArgumentException("Payment intent not found for order: " + request.razorpayOrderId()));

        if (!intent.getUserId().equals(user.getId())) {
            throw new IllegalArgumentException("Order does not belong to authenticated user");
        }

        if ("CAPTURED".equals(intent.getStatus())) {
            Account wallet = accountRepository.findById(intent.getWalletAccountId())
                    .orElseGet(() -> getOrCreateUserWallet(user));
            JournalEntry journal = intent.getJournalId() != null
                    ? journalEntryRepository.findById(intent.getJournalId()).orElse(null)
                    : null;
            return new VerifyRazorpayPaymentResponse(
                    intent.getId(),
                    intent.getGatewayOrderId(),
                    intent.getGatewayPaymentId(),
                    intent.getStatus(),
                    journal != null ? TransactionViewMapper.formatJournalCode(journal) : null,
                    true,
                    buildWalletSummary(user, wallet),
                    journal != null ? toTransactionResponse(journal, wallet) : null
            );
        }

        boolean validSignature = razorpayGatewayService.verifyPaymentSignature(
                request.razorpayOrderId(),
                request.razorpayPaymentId(),
                request.razorpaySignature()
        );
        if (!validSignature) {
            throw new IllegalArgumentException("Invalid Razorpay payment signature");
        }

        razorpayGatewayService.ensurePaymentCaptured(
                request.razorpayPaymentId().trim(),
                intent.getAmount(),
                intent.getCurrency()
        );

        CaptureResult captured = captureIntentToLedger(
                intent,
                request.razorpayPaymentId().trim(),
                "USER",
                String.valueOf(user.getId())
        );

        Account wallet = accountRepository.findById(intent.getWalletAccountId())
                .orElseGet(() -> getOrCreateUserWallet(user));

        return new VerifyRazorpayPaymentResponse(
                intent.getId(),
                intent.getGatewayOrderId(),
                intent.getGatewayPaymentId(),
                intent.getStatus(),
                TransactionViewMapper.formatJournalCode(captured.journal()),
                captured.idempotentReplay(),
                buildWalletSummary(user, wallet),
                toTransactionResponse(captured.journal(), wallet)
        );
    }

    @Transactional
    public void recordFailedPayment(CurrentUser currentUser, FailRazorpayPaymentRequest request) {
        AppUser user = resolveAppUser(currentUser);
        PaymentIntent intent = paymentIntentRepository.findByGatewayOrderId(request.razorpayOrderId().trim())
                .orElseThrow(() -> new IllegalArgumentException("Payment intent not found for order: " + request.razorpayOrderId()));

        if (!intent.getUserId().equals(user.getId())) {
            throw new IllegalArgumentException("Order does not belong to authenticated user");
        }
        if ("CAPTURED".equals(intent.getStatus())) {
            return;
        }
        intent.setStatus("FAILED");
        intent.setFailureReason(StringUtils.hasText(request.reason()) ? request.reason().trim() : "Payment failed or cancelled at Razorpay Checkout");
        paymentIntentRepository.save(intent);
    }

    @Transactional
    public RazorpayWebhookResponse handleWebhook(String rawBody, String signature, String eventIdHeader) {
        boolean signatureOk = razorpayGatewayService.verifyWebhookSignature(rawBody, signature);
        String eventType = "unknown";
        String eventId = StringUtils.hasText(eventIdHeader) ? eventIdHeader.trim() : null;
        String orderId = null;
        String paymentId = null;

        try {
            JsonNode root = objectMapper.readTree(rawBody);
            if (root.hasNonNull("event")) {
                eventType = root.get("event").asString();
            }
            if (!StringUtils.hasText(eventId) && root.hasNonNull("id")) {
                eventId = root.get("id").asString();
            }
            JsonNode paymentEntity = root.path("payload").path("payment").path("entity");
            if (!paymentEntity.isMissingNode()) {
                orderId = paymentEntity.path("order_id").asString(null);
                paymentId = paymentEntity.path("id").asString(null);
            }
        } catch (Exception ignored) {
            // Keep rawBody audit even if JSON parsing fails.
        }

        if (!StringUtils.hasText(eventId)) {
            eventId = "sha256_" + sha256Short(rawBody);
        }

        Optional<GatewayWebhookLog> existingLog = webhookLogRepository.findByGatewayAndGatewayEventId("RAZORPAY", eventId);
        if (existingLog.isPresent()) {
            return new RazorpayWebhookResponse(
                    eventId,
                    eventType,
                    signatureOk,
                    true,
                    "DUPLICATE_IGNORED",
                    "Webhook " + eventId + " already processed. Ignored; wallet not credited again."
            );
        }

        PaymentIntent intent = StringUtils.hasText(orderId)
                ? paymentIntentRepository.findByGatewayOrderId(orderId).orElse(null)
                : null;

        GatewayWebhookLog log = new GatewayWebhookLog();
        log.setGateway("RAZORPAY");
        log.setGatewayEventId(eventId);
        log.setEventType(eventType);
        log.setPaymentIntentId(intent != null ? intent.getId() : null);
        log.setPayload(isValidJson(rawBody) ? rawBody : "{}");
        log.setRawBody(rawBody);
        log.setSignatureOk(signatureOk);
        log.setProcessedAt(Instant.now());

        if (!signatureOk) {
            log.setProcessResult("INVALID_SIGNATURE");
            webhookLogRepository.save(log);
            return new RazorpayWebhookResponse(
                    eventId,
                    eventType,
                    false,
                    false,
                    "INVALID_SIGNATURE",
                    "Razorpay webhook signature verification failed"
            );
        }

        if (("payment.captured".equals(eventType) || "order.paid".equals(eventType))
                && intent != null
                && StringUtils.hasText(paymentId)) {
            CaptureResult capture = captureIntentToLedger(intent, paymentId, "GATEWAY", "RAZORPAY");
            log.setProcessResult(capture.idempotentReplay() ? "ALREADY_CAPTURED" : "CAPTURED");
        } else if ("payment.failed".equals(eventType) && intent != null && !"CAPTURED".equals(intent.getStatus())) {
            intent.setStatus("FAILED");
            intent.setFailureReason("Gateway reported payment.failed webhook");
            paymentIntentRepository.save(intent);
            log.setProcessResult("MARKED_FAILED");
        } else {
            log.setProcessResult("RECORDED");
        }

        webhookLogRepository.save(log);
        return new RazorpayWebhookResponse(
                eventId,
                eventType,
                true,
                false,
                log.getProcessResult(),
                "Razorpay webhook processed (" + log.getProcessResult() + ")"
        );
    }

    private CaptureResult captureIntentToLedger(
            PaymentIntent intent,
            String gatewayPaymentId,
            String actorType,
            String actorId
    ) {
        if ("CAPTURED".equals(intent.getStatus()) && intent.getJournalId() != null) {
            JournalEntry existingJournal = journalEntryRepository.findById(intent.getJournalId())
                    .orElseThrow(() -> new IllegalStateException("Captured intent missing journal entry"));
            return new CaptureResult(existingJournal, true);
        }

        Account clearing = accountRepository.findByAccountNo(PLATFORM_CLEARING_ACCOUNT_NO)
                .orElseThrow(() -> new IllegalStateException("Platform clearing account PLT-1200 not found"));

        JournalEntry journal = new JournalEntry();
        journal.setType("TOPUP");
        journal.setReferenceType("PAYMENT_INTENT");
        journal.setReferenceId(String.valueOf(intent.getId()));
        journal.setActorType(actorType);
        journal.setActorId(actorId);
        journal.setMemo("Razorpay test top-up (" + gatewayPaymentId + ")");
        JournalEntry savedJournal = journalEntryRepository.saveAndFlush(journal);

        Posting debit = new Posting();
        debit.setJournalId(savedJournal.getId());
        debit.setAccountId(clearing.getId());
        debit.setDirection("DEBIT");
        debit.setAmount(intent.getAmount());

        Posting credit = new Posting();
        credit.setJournalId(savedJournal.getId());
        credit.setAccountId(intent.getWalletAccountId());
        credit.setDirection("CREDIT");
        credit.setAmount(intent.getAmount());

        postingRepository.saveAllAndFlush(List.of(debit, credit));

        intent.setStatus("CAPTURED");
        intent.setGatewayPaymentId(gatewayPaymentId);
        intent.setJournalId(savedJournal.getId());
        intent.setFailureReason(null);
        paymentIntentRepository.saveAndFlush(intent);

        JournalEntry refreshedJournal = journalEntryRepository.findById(savedJournal.getId()).orElse(savedJournal);
        return new CaptureResult(refreshedJournal, false);
    }

    AppUser resolveAppUser(CurrentUser currentUser) {
        if (StringUtils.hasText(currentUser.subject())) {
            Optional<AppUser> bySub = appUserRepository.findByKeycloakUserId(currentUser.subject());
            if (bySub.isPresent()) {
                return bySub.get();
            }
        }
        String realmName = currentUser.realm() == KeycloakRealm.STAFF
                ? securityProperties.admin().staffRealm()
                : securityProperties.admin().customerRealm();
        if (StringUtils.hasText(currentUser.username())) {
            Optional<AppUser> byUsername = appUserRepository.findByUsernameIgnoreCaseAndRealmName(
                    currentUser.username(),
                    realmName
            );
            if (byUsername.isPresent()) {
                return byUsername.get();
            }
        }
        throw new UserNotFoundException("Authenticated PayLedger user not found in payledger.app_user");
    }

    Account getOrCreateUserWallet(AppUser user) {
        return accountRepository.findByOwnerTypeAndOwnerIdAndType("USER", user.getId(), "USER_WALLET")
                .orElseGet(() -> {
                    Account account = new Account();
                    account.setAccountNo("AC" + (10000L + user.getId()));
                    account.setOwnerType("USER");
                    account.setOwnerId(user.getId());
                    account.setType("USER_WALLET");
                    account.setName(user.getName());
                    account.setCurrency("INR");
                    account.setNormalSide("CREDIT");
                    account.setAllowNegative(false);
                    account.setStatus("ACTIVE".equals(user.getStatus()) ? "ACTIVE" : "FROZEN");
                    return accountRepository.saveAndFlush(account);
                });
    }

    WalletSummaryResponse buildWalletSummary(AppUser user, Account wallet) {
        String tierCode = StringUtils.hasText(user.getTierCode()) ? user.getTierCode() : "BASIC";
        Tier tier = tierRepository.findById(tierCode).orElse(null);
        long balanceCap = tier != null ? tier.getBalanceCap() : 1_000_000L;
        long monthlyLoadLimit = tier != null ? tier.getMonthlyLoadLimit() : 1_000_000L;
        long p2pDailyLimit = tier != null ? tier.getP2pDailyLimit() : 0L;
        int txnCountDaily = tier != null ? tier.getTxnCountDaily() : 10;
        boolean p2pAllowed = tier != null && Boolean.TRUE.equals(tier.getP2pAllowed());
        String tierLabel = tier != null ? tier.getName() : ("FULL".equals(tierCode) ? "Full KYC" : "Basic (min KYC)");

        Long rawBalance = balanceSnapshotRepository.findBalanceByAccountId(wallet.getId());
        long balance = rawBalance != null ? rawBalance : 0L;

        Long rawHeld = holdRepository.sumActiveHeldAmountByAccountId(wallet.getId(), Instant.now());
        long heldAmount = rawHeld != null ? Math.max(0L, rawHeld) : 0L;
        long availableBalance = Math.max(0L, balance - heldAmount);

        Instant monthStart = LocalDate.now(ZoneOffset.UTC).withDayOfMonth(1).atStartOfDay().toInstant(ZoneOffset.UTC);
        Instant dayStart = LocalDate.now(ZoneOffset.UTC).atStartOfDay().toInstant(ZoneOffset.UTC);

        Long monthlyTopups = journalEntryRepository.sumTopupsSince(wallet.getId(), monthStart);
        Long p2pSentToday = transferRepository.sumP2pSentSince(wallet.getId(), dayStart);
        Long dailyTxnCount = journalEntryRepository.countTxnsSince(wallet.getId(), dayStart);

        return new WalletSummaryResponse(
                wallet.getAccountNo(),
                "2100",
                user.getName(),
                maskMobile(user.getMobile()),
                "INR",
                tierCode,
                tierLabel,
                walletStatus(wallet),
                StringUtils.hasText(user.getKycStatus()) ? user.getKycStatus() : "NOT_STARTED",
                availableBalance,
                balance,
                heldAmount,
                new WalletSummaryResponse.WalletLimitsResponse(
                        balanceCap,
                        monthlyLoadLimit,
                        monthlyTopups != null ? monthlyTopups : 0L,
                        p2pDailyLimit,
                        p2pSentToday != null ? p2pSentToday : 0L,
                        txnCountDaily,
                        dailyTxnCount != null ? dailyTxnCount : 0L,
                        p2pAllowed
                ),
                Instant.now()
        );
    }

    private WalletTransactionResponse toTransactionResponse(JournalEntry journal, Account wallet) {
        List<Posting> postings = postingRepository.findByJournalIdOrderByIdAsc(journal.getId());
        Set<Long> accountIds = new HashSet<>();
        accountIds.add(wallet.getId());
        for (Posting p : postings) {
            accountIds.add(p.getAccountId());
        }
        Map<Long, Account> accountsById = new HashMap<>(accountRepository.findAllById(accountIds).stream()
                .collect(Collectors.toMap(Account::getId, Function.identity(), (left, right) -> left)));
        accountsById.putIfAbsent(wallet.getId(), wallet);

        return TransactionViewMapper.toJournalTransactionResponse(journal, wallet, postings, accountsById);
    }

    private RazorpayOrderResponse toOrderResponse(PaymentIntent intent, AppUser user) {
        return new RazorpayOrderResponse(
                intent.getId(),
                intent.getGatewayOrderId(),
                intent.getAmount(),
                intent.getCurrency(),
                razorpayGatewayService.keyId(),
                intent.getStatus(),
                intent.getIdempotencyKey(),
                user.getName(),
                user.getEmail(),
                user.getMobile()
        );
    }

    static String walletStatus(Account wallet) {
        return "CLOSED".equals(wallet.getStatus()) ? "SUSPENDED" : wallet.getStatus();
    }

    static String maskMobile(String mobile) {
        if (!StringUtils.hasText(mobile) || mobile.length() < 5) {
            return "Not set";
        }
        return mobile.substring(0, 2) + "•••••" + mobile.substring(mobile.length() - 3);
    }

    static String sha256Hex(String text) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (Exception ex) {
            throw new IllegalStateException("SHA-256 hashing unavailable", ex);
        }
    }

    private static String sha256Short(String text) {
        try {
            return sha256Hex(text).substring(0, 24);
        } catch (Exception ex) {
            return UUID.randomUUID().toString();
        }
    }

    private boolean isValidJson(String rawBody) {
        try {
            objectMapper.readTree(rawBody);
            return true;
        } catch (Exception ex) {
            return false;
        }
    }

    private record CaptureResult(JournalEntry journal, boolean idempotentReplay) {
    }
}
