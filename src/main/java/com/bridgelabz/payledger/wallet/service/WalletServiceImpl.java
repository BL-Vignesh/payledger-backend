package com.bridgelabz.payledger.wallet.service;

import com.bridgelabz.payledger.ledger.LedgerDtos.JournalEntrySummaryDto;
import com.bridgelabz.payledger.ledger.service.LedgerService;
import com.bridgelabz.payledger.user.AppUser;
import com.bridgelabz.payledger.user.AppUserRepository;
import com.bridgelabz.payledger.wallet.WalletDtos.MerchantPayeeDto;
import com.bridgelabz.payledger.wallet.WalletDtos.PayMerchantResponse;
import com.bridgelabz.payledger.wallet.WalletDtos.PinStatusResponse;
import com.bridgelabz.payledger.wallet.WalletDtos.SagaStepDto;
import com.bridgelabz.payledger.wallet.WalletDtos.SetPinRequest;
import com.bridgelabz.payledger.wallet.WalletDtos.TransferRequest;
import com.bridgelabz.payledger.wallet.WalletDtos.WalletLimitsDto;
import com.bridgelabz.payledger.wallet.WalletDtos.WalletSummaryDto;
import com.bridgelabz.payledger.wallet.WalletDtos.WalletTransactionDto;
import com.bridgelabz.payledger.wallet.repository.WalletRepository;
import com.bridgelabz.payledger.wallet.repository.WalletRepository.AccountSnapshotRow;
import com.bridgelabz.payledger.wallet.repository.WalletRepository.MerchantAccountRow;
import com.bridgelabz.payledger.wallet.repository.WalletRepository.TierRow;
import com.bridgelabz.payledger.wallet.repository.WalletRepository.TransferPostResult;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

@Service
public class WalletServiceImpl implements WalletService {

    private final AppUserRepository appUserRepository;
    private final LedgerService ledgerService;
    private final WalletRepository walletRepository;
    private final ObjectMapper objectMapper;
    private final BCryptPasswordEncoder passwordEncoder;

    public WalletServiceImpl(
            AppUserRepository appUserRepository,
            LedgerService ledgerService,
            WalletRepository walletRepository) {
        this.appUserRepository = appUserRepository;
        this.ledgerService = ledgerService;
        this.walletRepository = walletRepository;
        this.objectMapper = new ObjectMapper();
        this.passwordEncoder = new BCryptPasswordEncoder();
    }

    @Override
    @Transactional
    public WalletSummaryDto getWalletSummary(Authentication authentication) {
        AppUser user = resolveUser(authentication);
        ledgerService.ensureUserWalletAccount(user.getId(), user.getName());

        AccountSnapshotRow acct = walletRepository.findUserWalletSnapshot(user.getId());
        TierRow tier = walletRepository.findTierByCode(user.getTierCode());
        long heldPaise = walletRepository.sumActiveHolds(acct.id());
        long monthlyLoadedPaise = walletRepository.sumMonthlyCapturedTopups(user.getId());
        long p2pSentTodayPaise = walletRepository.sumP2pSentToday(acct.id());
        int txnCountToday = walletRepository.countTransfersToday(acct.id());

        long availablePaise = Math.max(0L, acct.balance() - heldPaise);

        return new WalletSummaryDto(
                acct.accountNo(),
                "2100",
                user.getName(),
                maskMobile(user.getMobile()),
                "INR",
                tier.code(),
                tier.name(),
                acct.status(),
                user.getKycStatus(),
                availablePaise,
                acct.balance(),
                heldPaise,
                new WalletLimitsDto(
                        tier.balanceCap(),
                        tier.monthlyLoadLimit(),
                        monthlyLoadedPaise,
                        tier.p2pDailyLimit(),
                        p2pSentTodayPaise,
                        tier.txnCountDaily(),
                        txnCountToday,
                        tier.p2pAllowed()
                ),
                acct.updatedAt()
        );
    }

    @Override
    @Transactional
    public List<WalletTransactionDto> getRecentTransactions(Authentication authentication, int limit) {
        AppUser user = resolveUser(authentication);
        ledgerService.ensureUserWalletAccount(user.getId(), user.getName());
        int safeLimit = Math.max(1, Math.min(limit, 50));

        long walletAccountId = walletRepository.findUserWalletAccountId(user.getId());
        return walletRepository.findRecentTransactions(walletAccountId, user.getId(), safeLimit);
    }

    @Override
    @Transactional(readOnly = true)
    public List<MerchantPayeeDto> getActiveMerchants() {
        return walletRepository.findActiveMerchants();
    }

    @Override
    @Transactional
    public PayMerchantResponse processTransfer(
            TransferRequest request,
            String idempotencyKeyHeader,
            Authentication authentication) {
        String transferType = request.type() != null ? request.type().trim().toUpperCase(Locale.ROOT) : "MERCHANT";
        if (request.amountPaise() < 100L) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Minimum transfer amount is ₹1.");
        }

        AppUser user = resolveUser(authentication);
        if (!"ACTIVE".equals(user.getStatus())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "Your account is " + user.getStatus().toLowerCase(Locale.ROOT) + ".");
        }
        if (request.pin() != null && !request.pin().isBlank() && hasPin(user)) {
            verifyUserPin(user, request.pin());
        }

        UUID idemKey = parseOrGenerateIdempotencyKey(idempotencyKeyHeader);

        if ("P2P".equals(transferType)) {
            return processP2pTransfer(request, user, idemKey, authentication);
        }
        if (!"MERCHANT".equals(transferType)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Unsupported transfer type: " + transferType + ".");
        }
        if (request.merchantId() == null || request.merchantId().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "merchantId is required.");
        }

        long merchantId;
        try {
            merchantId = Long.parseLong(request.merchantId().trim());
        } catch (NumberFormatException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid merchantId.");
        }

        String scope = "MERCHANT_TRANSFER:" + user.getId();
        Optional<String> cachedJson = walletRepository.findIdempotencyResponse(scope, idemKey);
        if (cachedJson.isPresent()) {
            PayMerchantResponse cached = objectMapper.readValue(cachedJson.get(), PayMerchantResponse.class);
            return new PayMerchantResponse(cached.summary(), cached.transaction(), true);
        }

        MerchantAccountRow merchant = walletRepository.findActiveMerchantById(merchantId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "Selected merchant was not found or is inactive."));

        WalletSummaryDto before = getWalletSummary(authentication);
        if (!"ACTIVE".equals(before.status())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Your wallet is not active for outgoing payments.");
        }
        if (before.availableBalancePaise() < request.amountPaise()) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY,
                    "Insufficient available balance.");
        }

        long feePaise = Math.round((request.amountPaise() * (double) merchant.mdrBps()) / 10_000.0);
        long fromAccountId = walletRepository.findUserWalletAccountId(user.getId());
        long feeAccountId = walletRepository.findPlatformFeeAccountId();

        TransferPostResult posted = walletRepository.executeMerchantTransfer(
                fromAccountId,
                merchant.accountId(),
                feeAccountId,
                request.amountPaise(),
                feePaise,
                idemKey,
                user.getId(),
                request.note()
        );

        WalletSummaryDto after = getWalletSummary(authentication);
        String journalId = "JE-" + posted.journalNo();
        JournalEntrySummaryDto journal = ledgerService.getJournal(journalId, authentication);

        String txnId = "TXN" + posted.transferNo();
        WalletTransactionDto txn = new WalletTransactionDto(
                txnId,
                "MERCHANT",
                "DEBIT",
                request.amountPaise(),
                feePaise,
                merchant.name(),
                request.note(),
                "COMPLETED",
                null,
                null,
                posted.createdAt(),
                idemKey.toString(),
                journalId,
                List.of(
                        new SagaStepDto("Validate request and limits", "done", "Active wallet & balance verified"),
                        new SagaStepDto("Place hold on funds", "done", "Funds held"),
                        new SagaStepDto("Fraud check", "done", "Merchant QR payment cleared"),
                        new SagaStepDto("Post journal to ledger", "done", journalId),
                        new SagaStepDto("Capture hold and complete", "done", txnId + " completed")
                ),
                journal
        );

        PayMerchantResponse response = new PayMerchantResponse(after, txn, false);
        String requestHash = sha256Hex(merchantId + ":" + request.amountPaise());
        String responseJson = objectMapper.writeValueAsString(response);
        walletRepository.saveIdempotencyResponse(
                scope, idemKey, "POST /api/v1/transfers", requestHash, 200, responseJson);

        return response;
    }

    private PayMerchantResponse processP2pTransfer(
            TransferRequest request,
            AppUser sender,
            UUID idemKey,
            Authentication authentication) {
        if (request.recipientId() == null || request.recipientId().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "recipientId is required.");
        }

        String scope = "P2P_TRANSFER:" + sender.getId();
        Optional<String> cachedJson = walletRepository.findIdempotencyResponse(scope, idemKey);
        if (cachedJson.isPresent()) {
            PayMerchantResponse cached = objectMapper.readValue(cachedJson.get(), PayMerchantResponse.class);
            return new PayMerchantResponse(cached.summary(), cached.transaction(), true);
        }

        WalletSummaryDto before = getWalletSummary(authentication);
        if (!"ACTIVE".equals(before.status()) || !before.limits().p2pAllowed()
                || !"APPROVED".equalsIgnoreCase(before.kycStatus())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "Full KYC and an active wallet are required to send money.");
        }
        if (before.availableBalancePaise() < request.amountPaise()) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY,
                    "Insufficient available balance.");
        }
        if (before.limits().p2pSentTodayPaise() + request.amountPaise() > before.limits().p2pDailyLimitPaise()) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY,
                    "Exceeds your daily P2P transfer limit.");
        }
        if (before.limits().txnCountToday() >= before.limits().txnCountDailyLimit()) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY,
                    "Daily transaction count limit reached.");
        }

        AppUser recipient = resolveRecipient(request.recipientId().trim());
        if (recipient.getId().equals(sender.getId())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Cannot send money to your own wallet.");
        }

        ledgerService.ensureUserWalletAccount(recipient.getId(), recipient.getName());
        long fromAccountId = walletRepository.findUserWalletAccountId(sender.getId());
        long toAccountId = walletRepository.findUserWalletAccountId(recipient.getId());

        TransferPostResult posted = walletRepository.executeP2pTransfer(
                fromAccountId,
                toAccountId,
                request.amountPaise(),
                idemKey,
                sender.getId(),
                request.note()
        );

        WalletSummaryDto after = getWalletSummary(authentication);
        String journalId = "JE-" + posted.journalNo();
        JournalEntrySummaryDto journal = ledgerService.getJournal(journalId, authentication);

        String txnId = "TXN" + posted.transferNo();
        WalletTransactionDto txn = new WalletTransactionDto(
                txnId,
                "P2P",
                "DEBIT",
                request.amountPaise(),
                0L,
                recipient.getName(),
                request.note(),
                "COMPLETED",
                null,
                null,
                posted.createdAt(),
                idemKey.toString(),
                journalId,
                List.of(
                        new SagaStepDto("Validate request and limits", "done", "Full KYC & daily limits verified"),
                        new SagaStepDto("Place hold on funds", "done", "Funds held"),
                        new SagaStepDto("Fraud check", "done", "P2P transfer cleared"),
                        new SagaStepDto("Post journal to ledger", "done", journalId),
                        new SagaStepDto("Capture hold and complete", "done", txnId + " completed")
                ),
                journal
        );

        PayMerchantResponse response = new PayMerchantResponse(after, txn, false);
        String requestHash = sha256Hex("P2P:" + recipient.getId() + ":" + request.amountPaise());
        String responseJson = objectMapper.writeValueAsString(response);
        walletRepository.saveIdempotencyResponse(
                scope, idemKey, "POST /api/v1/transfers", requestHash, 200, responseJson);

        return response;
    }

    private AppUser resolveRecipient(String identifier) {
        try {
            long numericId = Long.parseLong(identifier);
            return appUserRepository.findById(numericId)
                    .filter(u -> "ACTIVE".equals(u.getStatus()))
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                            "Recipient not found or inactive."));
        } catch (NumberFormatException ignored) {
            return walletRepository.findActiveUserIdByIdentifier(identifier)
                    .flatMap(appUserRepository::findById)
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                            "Recipient not found or inactive."));
        }
    }

    @Override
    @Transactional(readOnly = true)
    public PinStatusResponse getPinStatus(Authentication authentication) {
        AppUser user = resolveUser(authentication);
        return new PinStatusResponse(hasPin(user));
    }

    @Override
    @Transactional
    public PinStatusResponse setAppPin(SetPinRequest request, Authentication authentication) {
        AppUser user = resolveUser(authentication);
        if (hasPin(user)) {
            if (request.currentPin() == null || request.currentPin().isBlank()
                    || !passwordEncoder.matches(request.currentPin().trim(), user.getPinHash())) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Current App PIN is incorrect.");
            }
        }
        user.setPinHash(passwordEncoder.encode(request.pin().trim()));
        appUserRepository.save(user);
        return new PinStatusResponse(true);
    }

    private boolean hasPin(AppUser user) {
        return user.getPinHash() != null && !user.getPinHash().isBlank();
    }

    private void verifyUserPin(AppUser user, String rawPin) {
        if (!hasPin(user)) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY,
                    "App PIN is not set. Please set your App PIN in Profile first.");
        }
        if (rawPin == null || rawPin.isBlank() || !passwordEncoder.matches(rawPin.trim(), user.getPinHash())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Incorrect App PIN.");
        }
    }

    private UUID parseOrGenerateIdempotencyKey(String header) {
        if (header == null || header.isBlank()) {
            return UUID.randomUUID();
        }
        try {
            return UUID.fromString(header.trim());
        } catch (IllegalArgumentException ex) {
            return UUID.nameUUIDFromBytes(header.trim().getBytes(StandardCharsets.UTF_8));
        }
    }

    private String sha256Hex(String input) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(input.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (Exception ex) {
            return "0".repeat(64);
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

    private String maskMobile(String mobile) {
        if (mobile == null || mobile.length() < 5) {
            return "98•••••000";
        }
        return mobile.substring(0, 2) + "•••••" + mobile.substring(mobile.length() - 3);
    }
}
