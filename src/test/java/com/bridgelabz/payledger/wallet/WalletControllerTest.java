package com.bridgelabz.payledger.wallet;

import com.bridgelabz.payledger.payment.PaymentDtos.CreateOrderRequest;
import com.bridgelabz.payledger.payment.PaymentDtos.CreateOrderResponse;
import com.bridgelabz.payledger.payment.PaymentDtos.TopupRequest;
import com.bridgelabz.payledger.payment.PaymentDtos.TopupResponse;
import com.bridgelabz.payledger.payment.service.PaymentService;
import com.bridgelabz.payledger.user.exception.UserGlobalExceptionHandler;
import com.bridgelabz.payledger.wallet.WalletDtos.WalletLimitsDto;
import com.bridgelabz.payledger.wallet.WalletDtos.WalletSummaryDto;
import com.bridgelabz.payledger.wallet.WalletDtos.WalletTransactionDto;
import com.bridgelabz.payledger.wallet.service.WalletService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class WalletControllerTest {

    @Mock
    private WalletService walletService;

    @Mock
    private PaymentService paymentService;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders
                .standaloneSetup(new WalletController(walletService, paymentService))
                .setControllerAdvice(new UserGlobalExceptionHandler())
                .build();
    }

    @Test
    void getWallet_returnsWalletSummary() throws Exception {
        WalletSummaryDto summary = new WalletSummaryDto(
                "AC10001", "2100", "Ananya Verma", "98•••••211", "INR",
                "BASIC", "Basic (phone verified)", "ACTIVE", "NOT_STARTED",
                0L, 0L, 0L,
                new WalletLimitsDto(1_000_000L, 1_000_000L, 0L, 0L, 0L, 10, 0, false),
                "2026-12-02T10:00:00Z"
        );
        when(walletService.getWalletSummary(any())).thenReturn(summary);

        mockMvc.perform(get("/api/v1/wallet")
                        .principal(new TestingAuthenticationToken("ananya@payledger.in", null, "ROLE_CUSTOMER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.walletId").value("AC10001"))
                .andExpect(jsonPath("$.ownerName").value("Ananya Verma"))
                .andExpect(jsonPath("$.tier").value("BASIC"))
                .andExpect(jsonPath("$.availableBalancePaise").value(0));
    }

    @Test
    void getTransactions_returnsRecentList() throws Exception {
        WalletTransactionDto txn = new WalletTransactionDto(
                "TXN90000001", "P2P", "DEBIT", 50_000L, 0L,
                "Varun Gill", "Lunch", "COMPLETED", null, null,
                "2026-12-02T10:00:00Z", "idem-1", "JE-200001", List.of(), null
        );
        when(walletService.getRecentTransactions(any(), eq(7))).thenReturn(List.of(txn));

        mockMvc.perform(get("/api/v1/wallet/transactions")
                        .param("limit", "7")
                        .principal(new TestingAuthenticationToken("ananya@payledger.in", null, "ROLE_CUSTOMER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value("TXN90000001"))
                .andExpect(jsonPath("$[0].amountPaise").value(50000))
                .andExpect(jsonPath("$[0].journalId").value("JE-200001"));
    }

    @Test
    void createTopupOrder_returnsOrderDetails() throws Exception {
        when(paymentService.createTopupOrder(any(CreateOrderRequest.class), any()))
                .thenReturn(new CreateOrderResponse("order_rzp123", 100_000L, "INR", "rzp_test_key", true));

        mockMvc.perform(post("/api/v1/wallet/topup/order")
                        .principal(new TestingAuthenticationToken("ananya@payledger.in", null, "ROLE_CUSTOMER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "amountPaise": 100000
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.orderId").value("order_rzp123"))
                .andExpect(jsonPath("$.amountPaise").value(100000))
                .andExpect(jsonPath("$.currency").value("INR"))
                .andExpect(jsonPath("$.keyId").value("rzp_test_key"))
                .andExpect(jsonPath("$.liveGateway").value(true));
    }

    @Test
    void topup_returnsUpdatedSummaryAndTransaction() throws Exception {
        WalletSummaryDto summary = new WalletSummaryDto(
                "AC10001", "2100", "Ananya Verma", "98•••••211", "INR",
                "BASIC", "Basic (min KYC)", "ACTIVE", "NOT_STARTED",
                100_000L, 100_000L, 0L,
                new WalletLimitsDto(1_000_000L, 1_000_000L, 100_000L, 0L, 0L, 10, 0, false),
                "2026-12-02T10:00:00Z"
        );
        WalletTransactionDto txn = new WalletTransactionDto(
                "TOP1", "TOPUP", "CREDIT", 100_000L, 0L,
                "Added from bank (test mode)", null, "COMPLETED", null, null,
                "2026-12-02T10:00:00Z", "idem-top1", "JE-200001", List.of(), null
        );
        when(paymentService.topupWallet(any(TopupRequest.class), any()))
                .thenReturn(new TopupResponse(summary, txn));

        mockMvc.perform(post("/api/v1/wallet/topup")
                        .principal(new TestingAuthenticationToken("ananya@payledger.in", null, "ROLE_CUSTOMER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "amountPaise": 100000,
                                  "orderId": "order_PL123",
                                  "paymentId": "pay_PL123"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.summary.availableBalancePaise").value(100000))
                .andExpect(jsonPath("$.transaction.status").value("COMPLETED"))
                .andExpect(jsonPath("$.transaction.journalId").value("JE-200001"));
    }

    @Test
    void topup_returns400_whenBelowMinimum100Rupees() throws Exception {
        mockMvc.perform(post("/api/v1/wallet/topup")
                        .principal(new TestingAuthenticationToken("ananya@payledger.in", null, "ROLE_CUSTOMER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "amountPaise": 5000
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.statusCode").value(400));
    }

    @Test
    void getWallet_returns404_whenUserProfileMissing() throws Exception {
        when(walletService.getWalletSummary(any()))
                .thenThrow(new ResponseStatusException(HttpStatus.NOT_FOUND, "Wallet profile not found"));

        mockMvc.perform(get("/api/v1/wallet")
                        .principal(new TestingAuthenticationToken("missing@payledger.in", null, "ROLE_CUSTOMER")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.statusCode").value(404));
    }
}
