package com.bridgelabz.payledger.ledger.service;

import com.bridgelabz.payledger.ledger.LedgerDtos.JournalEntrySummaryDto;
import com.bridgelabz.payledger.ledger.LedgerDtos.JournalPostingLineDto;
import com.bridgelabz.payledger.ledger.repository.LedgerRepository;
import com.bridgelabz.payledger.ledger.repository.LedgerRepository.JournalHeaderRow;
import com.bridgelabz.payledger.ledger.repository.LedgerRepository.JournalPostingRow;
import com.bridgelabz.payledger.user.AppUser;
import com.bridgelabz.payledger.user.AppUserRepository;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

@Service
public class LedgerServiceImpl implements LedgerService {

    private final LedgerRepository ledgerRepository;
    private final AppUserRepository appUserRepository;

    public LedgerServiceImpl(LedgerRepository ledgerRepository, AppUserRepository appUserRepository) {
        this.ledgerRepository = ledgerRepository;
        this.appUserRepository = appUserRepository;
    }

    @Override
    @Transactional
    public String ensureUserWalletAccount(Long userId, String userName) {
        String existing = ledgerRepository.findUserWalletAccountNo(userId).orElse(null);
        if (existing != null) {
            return existing;
        }
        String accountNo = "AC" + (10000L + userId);
        ledgerRepository.insertUserWalletAccount(accountNo, userId, userName);
        return accountNo;
    }

    @Override
    @Transactional(readOnly = true)
    public JournalEntrySummaryDto getJournal(String journalId, Authentication authentication) {
        long parsedNo = parseJournalNo(journalId);

        JournalHeaderRow header = ledgerRepository.findJournalHeader(parsedNo)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "Journal not found: " + journalId));

        List<JournalPostingRow> postingRows = ledgerRepository.findPostingsByJournalId(header.id());
        enforceCustomerOwnershipIfApplicable(authentication, postingRows);

        List<JournalPostingLineDto> lines = postingRows.stream()
                .map(p -> new JournalPostingLineDto(
                        p.accountNo(),
                        p.accountName(),
                        p.accountType(),
                        p.direction(),
                        p.amountPaise()
                ))
                .toList();

        String reversesDisplayId = header.reversesJournalNo() != null
                ? "JE-" + header.reversesJournalNo()
                : null;

        return new JournalEntrySummaryDto(
                "JE-" + header.journalNo(),
                header.type(),
                header.referenceId(),
                header.postedAt(),
                reversesDisplayId,
                lines
        );
    }

    private void enforceCustomerOwnershipIfApplicable(Authentication authentication, List<JournalPostingRow> postingRows) {
        if (authentication == null) {
            return;
        }
        boolean isStaff = authentication.getAuthorities().stream()
                .anyMatch(a -> !a.getAuthority().equals("ROLE_CUSTOMER") && !a.getAuthority().equals("ROLE_MERCHANT"));
        if (isStaff) {
            return;
        }

        String email = extractEmail(authentication);
        AppUser user = appUserRepository.findByEmailIgnoreCase(email)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "Access denied"));

        Long userWalletAccountId = ledgerRepository.findUserWalletAccountId(user.getId()).orElse(null);
        boolean participates = userWalletAccountId != null && postingRows.stream()
                .anyMatch(p -> userWalletAccountId.equals(p.accountPk()));
        if (!participates) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "You do not have permission to view this journal.");
        }
    }

    private String extractEmail(Authentication authentication) {
        if (authentication.getPrincipal() instanceof Jwt jwt) {
            String email = jwt.getClaimAsString("email");
            if (email != null && !email.isBlank()) {
                return email;
            }
        }
        return authentication.getName();
    }

    private long parseJournalNo(String journalId) {
        String normalized = journalId == null ? "" : journalId.trim().toUpperCase();
        if (normalized.startsWith("JE-")) {
            normalized = normalized.substring(3);
        }
        try {
            return Long.parseLong(normalized);
        } catch (NumberFormatException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Invalid journal id format: " + journalId);
        }
    }
}
