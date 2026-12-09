package com.bridgelabz.payledger.service;

import com.bridgelabz.payledger.dto.MerchantResponse;
import com.bridgelabz.payledger.entity.Account;
import com.bridgelabz.payledger.entity.AppUser;
import com.bridgelabz.payledger.entity.Merchant;
import com.bridgelabz.payledger.entity.MerchantQr;
import com.bridgelabz.payledger.exception.UserNotFoundException;
import com.bridgelabz.payledger.repository.AccountRepository;
import com.bridgelabz.payledger.repository.AppUserRepository;
import com.bridgelabz.payledger.repository.MerchantQrRepository;
import com.bridgelabz.payledger.repository.MerchantRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Manages active merchant QR directory queries and ensures existing active {@code MERCHANT}
 * users have a merchant profile, active QR payload, and settlement ledger account without adding extra users.
 */
@Service
public class MerchantDirectoryService {

    private static final int DEFAULT_MERCHANT_MDR_BPS = 150; // 1.50%

    private final MerchantRepository merchantRepository;
    private final MerchantQrRepository merchantQrRepository;
    private final AccountRepository accountRepository;
    private final AppUserRepository appUserRepository;
    private final WalletAccountService walletAccountService;

    public MerchantDirectoryService(
            MerchantRepository merchantRepository,
            MerchantQrRepository merchantQrRepository,
            AccountRepository accountRepository,
            AppUserRepository appUserRepository,
            WalletAccountService walletAccountService
    ) {
        this.merchantRepository = merchantRepository;
        this.merchantQrRepository = merchantQrRepository;
        this.accountRepository = accountRepository;
        this.appUserRepository = appUserRepository;
        this.walletAccountService = walletAccountService;
    }

    @Transactional
    public List<MerchantResponse> getActiveMerchants() {
        List<Merchant> merchants = merchantRepository.findByStatusOrderByIdAsc("ACTIVE");
        if (merchants.isEmpty()) {
            return List.of();
        }

        List<Long> merchantIds = merchants.stream().map(Merchant::getId).toList();
        Map<Long, MerchantQr> qrByMerchantId = merchantQrRepository
                .findByMerchantIdInAndActiveTrue(merchantIds)
                .stream()
                .collect(Collectors.toMap(MerchantQr::getMerchantId, Function.identity(), (left, right) -> left));

        Map<Long, Account> accountByMerchantId = accountRepository
                .findByOwnerTypeAndOwnerIdInAndType("MERCHANT", merchantIds, "MERCHANT")
                .stream()
                .collect(Collectors.toMap(Account::getOwnerId, Function.identity(), (left, right) -> left));

        List<MerchantResponse> responses = new ArrayList<>(merchants.size());
        for (Merchant merchant : merchants) {
            MerchantQr qr = qrByMerchantId.get(merchant.getId());
            if (qr == null) {
                continue;
            }
            Account merchantAccount = accountByMerchantId.computeIfAbsent(
                    merchant.getId(),
                    ignored -> walletAccountService.getOrCreateMerchantAccount(merchant)
            );
            responses.add(new MerchantResponse(
                    String.valueOf(merchant.getId()),
                    merchantAccount.getAccountNo(),
                    merchant.getName(),
                    merchant.getCategory(),
                    merchant.getMdrBps() != null ? merchant.getMdrBps() : 0,
                    qr.getQrPayload()
            ));
        }
        return responses;
    }

    @Transactional
    public ActiveMerchantTarget resolveActiveMerchant(String merchantIdInput) {
        if (!StringUtils.hasText(merchantIdInput)) {
            throw new IllegalArgumentException("Merchant ID is required");
        }
        long merchantId;
        try {
            merchantId = Long.parseLong(merchantIdInput.trim());
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException("Invalid merchantId: " + merchantIdInput);
        }

        Merchant merchant = merchantRepository.findByIdAndStatus(merchantId, "ACTIVE")
                .orElseThrow(() -> new UserNotFoundException("Selected merchant was not found or is inactive: " + merchantId));
        Account merchantAccount = walletAccountService.getOrCreateMerchantAccount(merchant);
        if (!"ACTIVE".equals(merchantAccount.getStatus())) {
            throw new IllegalStateException("Merchant settlement account is not active");
        }
        return new ActiveMerchantTarget(merchant, merchantAccount);
    }

    /**
     * Ensures every existing active user with role {@code MERCHANT} has a corresponding merchant profile,
     * QR payload, and settlement account so QR merchant payments work without creating extra users.
     */
    @Transactional
    public void ensureMerchantsForActiveMerchantUsers() {
        List<AppUser> users = appUserRepository.findAll();
        for (AppUser user : users) {
            if (!"MERCHANT".equalsIgnoreCase(user.getRole()) || !"ACTIVE".equalsIgnoreCase(user.getStatus())) {
                continue;
            }
            Merchant merchant = merchantRepository.findFirstByOwnerUserIdOrderByIdAsc(user.getId())
                    .orElseGet(() -> merchantRepository.saveAndFlush(
                            Merchant.active(user.getId(), user.getName(), "Retail", DEFAULT_MERCHANT_MDR_BPS)
                    ));
            if (merchantQrRepository.findByMerchantIdInAndActiveTrue(List.of(merchant.getId())).isEmpty()) {
                merchantQrRepository.saveAndFlush(MerchantQr.activeFor(
                        merchant.getId(),
                        "pl://pay/M" + (1000L + merchant.getId())
                ));
            }
            walletAccountService.getOrCreateMerchantAccount(merchant);
        }
    }

    public record ActiveMerchantTarget(Merchant merchant, Account settlementAccount) {
    }
}
