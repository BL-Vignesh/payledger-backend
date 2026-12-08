package com.bridgelabz.payledger.wallet;

import com.bridgelabz.payledger.user.exception.UserGlobalExceptionHandler;
import com.bridgelabz.payledger.wallet.WalletDtos.MerchantPayeeDto;
import com.bridgelabz.payledger.wallet.WalletDtos.PayMerchantResponse;
import com.bridgelabz.payledger.wallet.WalletDtos.TransferRequest;
import com.bridgelabz.payledger.wallet.WalletDtos.WalletLimitsDto;
import com.bridgelabz.payledger.wallet.WalletDtos.WalletSummaryDto;
import com.bridgelabz.payledger.wallet.WalletDtos.WalletTransactionDto;
import com.bridgelabz.payledger.wallet.service.WalletService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class WalletMerchantControllerTest {

    @Mock
    private WalletService walletService;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders
                .standaloneSetup(new WalletMerchantController(walletService))
                .setControllerAdvice(new UserGlobalExceptionHandler())
                .build();
    }

    @Test
    void listMerchants_returnsActiveMerchants() throws Exception {
        when(walletService.getActiveMerchants()).thenReturn(List.of(
                new MerchantPayeeDto("3", "AC10049", "Metro Mart", "Grocery", 150, "pl://pay/M703")
        ));

        mockMvc.perform(get("/api/v1/merchants")
                        .principal(new TestingAuthenticationToken("ananya@payledger.in", null, "ROLE_CUSTOMER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value("3"))
                .andExpect(jsonPath("$[0].qrPayload").value("pl://pay/M703"))
                .andExpect(jsonPath("$[0].mdrBps").value(150));
    }

    @Test
    void createTransfer_returnsPayMerchantResponse() throws Exception {
        WalletSummaryDto summary = new WalletSummaryDto(
                "AC10001", "2100", "Ananya Verma", "98•••••211", "INR",
                "BASIC", "Basic (min KYC)", "ACTIVE", "NOT_STARTED",
                100_000L, 100_000L, 0L,
                new WalletLimitsDto(1_000_000L, 1_000_000L, 200_000L, 0L, 0L, 10, 1, false),
                "2026-12-04T10:00:00Z"
        );
        WalletTransactionDto txn = new WalletTransactionDto(
                "TXN90000001", "MERCHANT", "DEBIT", 100_000L, 1_500L,
                "Metro Mart", null, "COMPLETED", null, null,
                "2026-12-04T10:00:00Z", "idem-m1", "JE-200001", List.of(), null
        );
        when(walletService.processTransfer(any(TransferRequest.class), eq("idem-m1"), any()))
                .thenReturn(new PayMerchantResponse(summary, txn));

        mockMvc.perform(post("/api/v1/transfers")
                        .header("Idempotency-Key", "idem-m1")
                        .principal(new TestingAuthenticationToken("ananya@payledger.in", null, "ROLE_CUSTOMER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "merchantId": "3",
                                  "amountPaise": 100000,
                                  "type": "MERCHANT"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.transaction.id").value("TXN90000001"))
                .andExpect(jsonPath("$.transaction.feePaise").value(1500))
                .andExpect(jsonPath("$.transaction.counterpartyName").value("Metro Mart"));
    }
}
