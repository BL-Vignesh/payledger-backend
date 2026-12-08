package com.bridgelabz.payledger.ledger.service;

import com.bridgelabz.payledger.ledger.LedgerDtos.JournalEntrySummaryDto;
import com.bridgelabz.payledger.ledger.repository.LedgerRepository;
import com.bridgelabz.payledger.ledger.repository.LedgerRepository.JournalHeaderRow;
import com.bridgelabz.payledger.ledger.repository.LedgerRepository.JournalPostingRow;
import com.bridgelabz.payledger.user.AppUser;
import com.bridgelabz.payledger.user.AppUserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class LedgerServiceImplTest {

    @Mock
    private LedgerRepository ledgerRepository;

    @Mock
    private AppUserRepository appUserRepository;

    private LedgerServiceImpl ledgerService;

    @BeforeEach
    void setUp() {
        ledgerService = new LedgerServiceImpl(ledgerRepository, appUserRepository);
    }

    @Test
    void getJournal_returnsJournal_whenCustomerOwnsParticipatingWallet() {
        AppUser user = new AppUser();
        user.setId(7L);
        user.setEmail("ravi@payledger.in");

        when(ledgerRepository.findJournalHeader(200001L)).thenReturn(Optional.of(
                new JournalHeaderRow(1L, 200001L, "TOPUP", "10", "2026-12-03T05:00:00Z", null)
        ));
        when(ledgerRepository.findPostingsByJournalId(1L)).thenReturn(List.of(
                new JournalPostingRow(2L, "PLT-1200", "Gateway clearing", "GATEWAY_CLEARING", "DEBIT", 100_000L),
                new JournalPostingRow(7L, "AC10007", "Ravi Kumar", "USER_WALLET", "CREDIT", 100_000L)
        ));
        when(appUserRepository.findByEmailIgnoreCase("ravi@payledger.in")).thenReturn(Optional.of(user));
        when(ledgerRepository.findUserWalletAccountId(7L)).thenReturn(Optional.of(7L));

        JournalEntrySummaryDto result = ledgerService.getJournal(
                "JE-200001", new TestingAuthenticationToken("ravi@payledger.in", null, "ROLE_CUSTOMER"));

        assertThat(result.id()).isEqualTo("JE-200001");
        assertThat(result.lines()).hasSize(2);
    }

    @Test
    void getJournal_throwsForbidden_whenCustomerDoesNotParticipate() {
        AppUser otherUser = new AppUser();
        otherUser.setId(99L);
        otherUser.setEmail("other@payledger.in");

        when(ledgerRepository.findJournalHeader(200001L)).thenReturn(Optional.of(
                new JournalHeaderRow(1L, 200001L, "TOPUP", "10", "2026-12-03T05:00:00Z", null)
        ));
        when(ledgerRepository.findPostingsByJournalId(1L)).thenReturn(List.of(
                new JournalPostingRow(2L, "PLT-1200", "Gateway clearing", "GATEWAY_CLEARING", "DEBIT", 100_000L),
                new JournalPostingRow(7L, "AC10007", "Ravi Kumar", "USER_WALLET", "CREDIT", 100_000L)
        ));
        when(appUserRepository.findByEmailIgnoreCase("other@payledger.in")).thenReturn(Optional.of(otherUser));
        when(ledgerRepository.findUserWalletAccountId(99L)).thenReturn(Optional.of(99L));

        assertThatThrownBy(() -> ledgerService.getJournal(
                "JE-200001", new TestingAuthenticationToken("other@payledger.in", null, "ROLE_CUSTOMER")))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode())
                        .isEqualTo(HttpStatus.FORBIDDEN));
    }

    @Test
    void getJournal_throwsBadRequest_forMalformedJournalId() {
        assertThatThrownBy(() -> ledgerService.getJournal(
                "INVALID", new TestingAuthenticationToken("ravi@payledger.in", null, "ROLE_CUSTOMER")))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode())
                        .isEqualTo(HttpStatus.BAD_REQUEST));
    }
}
