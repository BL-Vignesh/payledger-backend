package com.bridgelabz.payledger.service;

import com.bridgelabz.payledger.dto.P2pRecipientResponse;
import com.bridgelabz.payledger.dto.SendMoneyRequest;
import com.bridgelabz.payledger.dto.SendMoneyResponse;
import com.bridgelabz.payledger.entity.Account;
import com.bridgelabz.payledger.entity.AppUser;
import com.bridgelabz.payledger.entity.KnownPayee;
import com.bridgelabz.payledger.repository.AccountRepository;
import com.bridgelabz.payledger.repository.AppUserRepository;
import com.bridgelabz.payledger.repository.KnownPayeeRepository;
import com.bridgelabz.payledger.security.CurrentUser;
import com.bridgelabz.payledger.security.KeycloakSecurityProperties;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Facade coordinating recipient directory listing and Open/Closed strategy dispatch
 * across registered {@link TransferProcessor} implementations ({@code P2P}, {@code MERCHANT}).
 */
@Service
public class TransferService {

    private final WalletAccountService walletAccountService;
    private final AppPinService appPinService;
    private final TransferSagaExecutor sagaExecutor;
    private final AppUserRepository appUserRepository;
    private final AccountRepository accountRepository;
    private final KnownPayeeRepository knownPayeeRepository;
    private final KeycloakSecurityProperties securityProperties;
    private final Map<String, TransferProcessor> processorsByType;

    public TransferService(
            WalletAccountService walletAccountService,
            AppPinService appPinService,
            TransferSagaExecutor sagaExecutor,
            AppUserRepository appUserRepository,
            AccountRepository accountRepository,
            KnownPayeeRepository knownPayeeRepository,
            KeycloakSecurityProperties securityProperties,
            List<TransferProcessor> processors
    ) {
        this.walletAccountService = walletAccountService;
        this.appPinService = appPinService;
        this.sagaExecutor = sagaExecutor;
        this.appUserRepository = appUserRepository;
        this.accountRepository = accountRepository;
        this.knownPayeeRepository = knownPayeeRepository;
        this.securityProperties = securityProperties;
        this.processorsByType = processors.stream()
                .collect(Collectors.toMap(
                        p -> p.type().toUpperCase(Locale.ROOT),
                        Function.identity()
                ));
    }

    /**
     * Lists active PayLedger customer/merchant recipients excluding the caller,
     * preloading wallet accounts in a single batch query.
     */
    @Transactional
    public List<P2pRecipientResponse> getP2pRecipients(CurrentUser currentUser) {
        AppUser sender = walletAccountService.resolveAppUser(currentUser);
        String customerRealm = StringUtils.hasText(securityProperties.admin().customerRealm())
                ? securityProperties.admin().customerRealm()
                : "payledger-customer";

        List<AppUser> candidates = appUserRepository.findByRealmNameAndStatusOrderByNameAsc(customerRealm, "ACTIVE")
                .stream()
                .filter(candidate -> !candidate.getId().equals(sender.getId()))
                .toList();
        if (candidates.isEmpty()) {
            return List.of();
        }

        Set<Long> knownPayeeAccountIds = knownPayeeRepository.findByUserId(sender.getId()).stream()
                .map(KnownPayee::getPayeeAccountId)
                .collect(Collectors.toCollection(HashSet::new));

        List<Long> candidateIds = candidates.stream().map(AppUser::getId).toList();
        Map<Long, Account> walletsByOwnerId = accountRepository
                .findByOwnerTypeAndOwnerIdInAndType("USER", candidateIds, "USER_WALLET")
                .stream()
                .collect(Collectors.toMap(Account::getOwnerId, Function.identity(), (left, right) -> left));

        List<P2pRecipientResponse> recipients = new ArrayList<>(candidates.size());
        for (AppUser candidate : candidates) {
            Account wallet = walletsByOwnerId.computeIfAbsent(
                    candidate.getId(),
                    ignored -> walletAccountService.getOrCreateUserWallet(candidate)
            );
            if (!"ACTIVE".equals(wallet.getStatus())) {
                continue;
            }
            recipients.add(new P2pRecipientResponse(
                    String.valueOf(candidate.getId()),
                    wallet.getAccountNo(),
                    candidate.getName(),
                    WalletAccountService.maskMobile(candidate.getMobile()),
                    StringUtils.hasText(candidate.getTierCode()) ? candidate.getTierCode() : "BASIC",
                    knownPayeeAccountIds.contains(wallet.getId())
            ));
        }

        recipients.sort(Comparator.comparing(P2pRecipientResponse::isRecentContact).reversed()
                .thenComparing(P2pRecipientResponse::name, String.CASE_INSENSITIVE_ORDER));
        return recipients;
    }

    /**
     * Dispatches a wallet transfer (P2P or MERCHANT) using idempotency key + App PIN checks.
     */
    @Transactional
    public SendMoneyResponse sendMoneyP2p(
            CurrentUser currentUser,
            String idempotencyKeyHeader,
            SendMoneyRequest request
    ) {
        String transferType = StringUtils.hasText(request.type())
                ? request.type().trim().toUpperCase(Locale.ROOT)
                : "P2P";
        TransferProcessor processor = processorsByType.get(transferType);
        if (processor == null) {
            throw new IllegalArgumentException("Unsupported transfer type: " + transferType);
        }

        AppUser sender = walletAccountService.resolveAppUser(currentUser);
        Account senderWallet = walletAccountService.requireActiveUserWallet(sender);
        appPinService.verifyTransferPin(sender, request.pin());
        UUID idempotencyKey = sagaExecutor.resolveIdempotencyKey(idempotencyKeyHeader);

        return processor.process(sender, senderWallet, idempotencyKey, request);
    }
}
