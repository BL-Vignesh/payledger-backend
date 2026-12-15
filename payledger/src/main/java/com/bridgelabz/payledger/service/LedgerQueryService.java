package com.bridgelabz.payledger.service;

import com.bridgelabz.payledger.dto.WalletTransactionResponse;
import com.bridgelabz.payledger.entity.Account;
import com.bridgelabz.payledger.entity.AppUser;
import com.bridgelabz.payledger.entity.JournalEntry;
import com.bridgelabz.payledger.entity.Merchant;
import com.bridgelabz.payledger.entity.Posting;
import com.bridgelabz.payledger.exception.UserNotFoundException;
import com.bridgelabz.payledger.repository.AccountRepository;
import com.bridgelabz.payledger.repository.JournalEntryRepository;
import com.bridgelabz.payledger.repository.MerchantRepository;
import com.bridgelabz.payledger.repository.PostingRepository;
import com.bridgelabz.payledger.security.CurrentUser;
import com.bridgelabz.payledger.security.KeycloakRealm;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Read-only ledger journal query service enforcing tenant/customer participant authorization.
 */
@Service
public class LedgerQueryService {

    private final JournalEntryRepository journalEntryRepository;
    private final PostingRepository postingRepository;
    private final AccountRepository accountRepository;
    private final MerchantRepository merchantRepository;
    private final WalletAccountService walletAccountService;

    public LedgerQueryService(
            JournalEntryRepository journalEntryRepository,
            PostingRepository postingRepository,
            AccountRepository accountRepository,
            MerchantRepository merchantRepository,
            WalletAccountService walletAccountService
    ) {
        this.journalEntryRepository = journalEntryRepository;
        this.postingRepository = postingRepository;
        this.accountRepository = accountRepository;
        this.merchantRepository = merchantRepository;
        this.walletAccountService = walletAccountService;
    }

    @Transactional(readOnly = true)
    public WalletTransactionResponse.JournalSummaryResponse getJournal(String journalId, CurrentUser currentUser) {
        long journalNo = parseJournalNo(journalId);
        JournalEntry journal = journalEntryRepository.findByJournalNo(journalNo)
                .orElseThrow(() -> new UserNotFoundException("Journal not found: " + journalId));

        List<Posting> postings = postingRepository.findByJournalIdOrderByIdAsc(journal.getId());
        enforceParticipantAccessIfCustomerRealm(currentUser, postings);

        Set<Long> accountIds = postings.stream()
                .map(Posting::getAccountId)
                .collect(Collectors.toCollection(HashSet::new));
        Map<Long, Account> accountsById = accountIds.isEmpty()
                ? Map.of()
                : accountRepository.findAllById(accountIds).stream()
                        .collect(Collectors.toMap(Account::getId, Function.identity(), (left, right) -> left));

        String reversesCode = null;
        if (journal.getReversesId() != null) {
            reversesCode = journalEntryRepository.findById(journal.getReversesId())
                    .map(TransactionViewMapper::formatJournalCode)
                    .orElse("JE-" + journal.getReversesId());
        }

        WalletTransactionResponse.JournalSummaryResponse base =
                TransactionViewMapper.buildJournalSummary(journal, postings, accountsById);
        return new WalletTransactionResponse.JournalSummaryResponse(
                base.id(),
                base.type(),
                base.referenceId(),
                base.postedAt(),
                base.lines(),
                reversesCode
        );
    }

    private void enforceParticipantAccessIfCustomerRealm(CurrentUser currentUser, List<Posting> postings) {
        if (currentUser.realm() == KeycloakRealm.STAFF) {
            return;
        }
        AppUser user = walletAccountService.resolveAppUser(currentUser);
        Set<Long> ownedAccountIds = new HashSet<>();
        accountRepository.findByOwnerTypeAndOwnerIdAndType("USER", user.getId(), "USER_WALLET")
                .map(Account::getId)
                .ifPresent(ownedAccountIds::add);

        if ("MERCHANT".equalsIgnoreCase(user.getRole())) {
            merchantRepository.findFirstByOwnerUserIdOrderByIdAsc(user.getId())
                    .flatMap(m -> accountRepository.findByOwnerTypeAndOwnerIdAndType("MERCHANT", m.getId(), "MERCHANT"))
                    .map(Account::getId)
                    .ifPresent(ownedAccountIds::add);
        }

        boolean participates = postings.stream().anyMatch(p -> ownedAccountIds.contains(p.getAccountId()));
        if (!participates) {
            throw new AccessDeniedException("You do not have permission to view this journal");
        }
    }

    private static long parseJournalNo(String journalId) {
        if (!StringUtils.hasText(journalId)) {
            throw new IllegalArgumentException("Invalid journal id format");
        }
        String normalized = journalId.trim().toUpperCase();
        if (normalized.startsWith("JE-")) {
            normalized = normalized.substring(3);
        }
        try {
            return Long.parseLong(normalized);
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException("Invalid journal id format: " + journalId);
        }
    }
}
