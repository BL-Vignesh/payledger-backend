package com.bridgelabz.payledger.ledger;

import com.bridgelabz.payledger.ledger.LedgerDtos.JournalEntrySummaryDto;
import com.bridgelabz.payledger.ledger.LedgerDtos.JournalPostingLineDto;
import com.bridgelabz.payledger.ledger.service.LedgerService;
import com.bridgelabz.payledger.user.exception.UserGlobalExceptionHandler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class LedgerControllerTest {

    @Mock
    private LedgerService ledgerService;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders
                .standaloneSetup(new LedgerController(ledgerService))
                .setControllerAdvice(new UserGlobalExceptionHandler())
                .build();
    }

    @Test
    void getJournal_returnsBalancedDoubleEntryLines() throws Exception {
        JournalEntrySummaryDto dto = new JournalEntrySummaryDto(
                "JE-200001", "P2P_TRANSFER", "TXN90000001", "2026-12-02T10:00:00Z", null,
                List.of(
                        new JournalPostingLineDto("AC10001", "Ananya Verma", "USER_WALLET", "DEBIT", 50_000L),
                        new JournalPostingLineDto("AC10002", "Varun Gill", "USER_WALLET", "CREDIT", 50_000L)
                )
        );
        when(ledgerService.getJournal(eq("JE-200001"), any())).thenReturn(dto);

        mockMvc.perform(get("/api/v1/ledger/journals/JE-200001")
                        .principal(new TestingAuthenticationToken("ananya@payledger.in", null, "ROLE_CUSTOMER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value("JE-200001"))
                .andExpect(jsonPath("$.lines[0].direction").value("DEBIT"))
                .andExpect(jsonPath("$.lines[1].direction").value("CREDIT"));
    }

    @Test
    void getJournal_returns404_whenNotFound() throws Exception {
        when(ledgerService.getJournal(eq("JE-999999"), any()))
                .thenThrow(new ResponseStatusException(HttpStatus.NOT_FOUND, "Journal not found: JE-999999"));

        mockMvc.perform(get("/api/v1/ledger/journals/JE-999999")
                        .principal(new TestingAuthenticationToken("ananya@payledger.in", null, "ROLE_CUSTOMER")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.statusCode").value(404));
    }
}
