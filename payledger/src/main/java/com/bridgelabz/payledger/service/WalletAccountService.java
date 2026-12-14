package com.bridgelabz.payledger.service;

import com.bridgelabz.payledger.dto.WalletSummaryResponse;
import com.bridgelabz.payledger.entity.Account;
import com.bridgelabz.payledger.entity.AppUser;
import com.bridgelabz.payledger.entity.Merchant;
import com.bridgelabz.payledger.entity.Tier;
import com.bridgelabz.payledger.exception.UserNotFoundException;
import com.bridgelabz.payledger.repository.AccountRepository;
import com.bridgelabz.payledger.repository.AppUserRepository;
import com.bridgelabz.payledger.repository.BalanceSnapshotRepository;
import com.bridgelabz.payledger.repository.HoldRepository;
import com.bridgelabz.payledger.repository.JournalEntryRepository;
import com.bridgelabz.payledger.repository.TierRepository;
import com.bridgelabz.payledger.repository.TransferRepository;
import com.bridgelabz.payledger.security.CurrentUser;
import com.bridgelabz.payledger.security.KeycloakRealm;
import com.bridgelabz.payledger.security.KeycloakSecurityProperties;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Optional;

/**
 * Shared single-responsibility service for resolving authenticated PayLedger users,
 * provisioning wallet/merchant ledger accounts, and computing wallet summary snapshots & tier limits.
 */
@Service
public class WalletAccountService {

    private static final long DEFAULT_CAP_PAISE = 1_000_000L;
    private static final int DEFAULT_TXN_DAILY_LIMIT = 10;
    private static final long DEFAULT_FULL_CAP_PAISE = 20_000_000L;
    private static final long DEFAULT_FULL_P2P_DAILY_LIMIT = 5_000_000L;
    private static final int DEFAULT_FULL_TXN_DAILY_LIMIT = 20;

    private final AppUserRepository appUserRepository;
    private final TierRepository tierRepository;
    private final AccountRepository accountRepository;
    private final BalanceSnapshotRepository balanceSnapshotRepository;
    private final HoldRepository holdRepository;
    private final JournalEntryRepository journalEntryRepository;
    private final TransferRepository transferRepository;
    private final KeycloakSecurityProperties securityProperties;

    public WalletAccountService(
            AppUserRepository appUserRepository,
            TierRepository tierRepository,
            AccountRepository accountRepository,
            BalanceSnapshotRepository balanceSnapshotRepository,
            HoldRepository holdRepository,
            JournalEntryRepository journalEntryRepository,
            TransferRepository transferRepository,
            KeycloakSecurityProperties securityProperties
    ) {
        this.appUserRepository = appUserRepository;
        this.tierRepository = tierRepository;
        this.accountRepository = accountRepository;
        this.balanceSnapshotRepository = balanceSnapshotRepository;
        this.holdRepository = holdRepository;
        this.journalEntryRepository = journalEntryRepository;
        this.transferRepository = transferRepository;
        this.securityProperties = securityProperties;
    }

    @Transactional(readOnly = true)
    public AppUser resolveAppUser(CurrentUser currentUser) {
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

    @Transactional
    public Account getOrCreateUserWallet(AppUser user) {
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

    @Transactional
    public Account getOrCreateMerchantAccount(Merchant merchant) {
        return accountRepository.findByOwnerTypeAndOwnerIdAndType("MERCHANT", merchant.getId(), "MERCHANT")
                .orElseGet(() -> {
                    Account account = new Account();
                    account.setAccountNo("MC" + (10000L + merchant.getId()));
                    account.setOwnerType("MERCHANT");
                    account.setOwnerId(merchant.getId());
                    account.setType("MERCHANT");
                    account.setName(merchant.getName());
                    account.setCurrency("INR");
                    account.setNormalSide("CREDIT");
                    account.setAllowNegative(false);
                    account.setStatus("ACTIVE".equals(merchant.getStatus()) ? "ACTIVE" : "FROZEN");
                    return accountRepository.saveAndFlush(account);
                });
    }

    @Transactional(readOnly = true)
    public Account requireActiveUserWallet(AppUser user) {
        Account wallet = getOrCreateUserWallet(user);
        if (!"ACTIVE".equals(walletStatus(wallet)) || !"ACTIVE".equals(user.getStatus())) {
            throw new IllegalStateException("Wallet account is not active");
        }
        return wallet;
    }

    @Transactional(readOnly = true)
    public WalletSummaryResponse buildWalletSummary(AppUser user, Account wallet) {
        boolean kycApproved = "APPROVED".equalsIgnoreCase(user.getKycStatus());
        String tierCode = kycApproved
                ? "FULL"
                : (StringUtils.hasText(user.getTierCode()) ? user.getTierCode() : "BASIC");
        Tier tier = tierRepository.findById(tierCode).orElse(null);
        boolean isFullTier = "FULL".equalsIgnoreCase(tierCode) || kycApproved;
        long balanceCap = tier != null ? tier.getBalanceCap() : (isFullTier ? DEFAULT_FULL_CAP_PAISE : DEFAULT_CAP_PAISE);
        long monthlyLoadLimit = tier != null ? tier.getMonthlyLoadLimit() : (isFullTier ? DEFAULT_FULL_CAP_PAISE : DEFAULT_CAP_PAISE);
        long p2pDailyLimit = tier != null ? tier.getP2pDailyLimit() : (isFullTier ? DEFAULT_FULL_P2P_DAILY_LIMIT : 0L);
        int txnCountDaily = tier != null ? tier.getTxnCountDaily() : (isFullTier ? DEFAULT_FULL_TXN_DAILY_LIMIT : DEFAULT_TXN_DAILY_LIMIT);
        boolean p2pAllowed = tier != null ? Boolean.TRUE.equals(tier.getP2pAllowed()) : isFullTier;
        String tierLabel = tier != null ? tier.getName() : (isFullTier ? "Full KYC" : "Basic (min KYC)");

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

    public static String walletStatus(Account wallet) {
        return "CLOSED".equals(wallet.getStatus()) ? "SUSPENDED" : wallet.getStatus();
    }

    public static String maskMobile(String mobile) {
        if (!StringUtils.hasText(mobile) || mobile.length() < 5) {
            return "Not set";
        }
        return mobile.substring(0, 2) + "•••••" + mobile.substring(mobile.length() - 3);
    }
}
