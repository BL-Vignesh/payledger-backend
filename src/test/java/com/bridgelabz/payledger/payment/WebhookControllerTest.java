package com.bridgelabz.payledger.payment;

import com.bridgelabz.payledger.payment.PaymentDtos.WebhookResponse;
import com.bridgelabz.payledger.payment.service.PaymentService;
import com.bridgelabz.payledger.user.exception.UserGlobalExceptionHandler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.server.ResponseStatusException;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class WebhookControllerTest {

    @Mock
    private PaymentService paymentService;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders
                .standaloneSetup(new WebhookController(paymentService))
                .setControllerAdvice(new UserGlobalExceptionHandler())
                .build();
    }

    @Test
    void razorpayWebhook_returns200_whenSignatureValid() throws Exception {
        String body = "{\"event_id\":\"evt_123\",\"event\":\"payment.captured\"}";
        when(paymentService.handleRazorpayWebhook(eq(body), eq("valid-sig")))
                .thenReturn(new WebhookResponse("CAPTURED", "evt_123", "Webhook verified and processed."));

        mockMvc.perform(post("/webhooks/razorpay")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-Razorpay-Signature", "valid-sig")
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CAPTURED"))
                .andExpect(jsonPath("$.eventId").value("evt_123"));
    }

    @Test
    void razorpayWebhook_returns401_whenSignatureInvalid() throws Exception {
        String body = "{\"event_id\":\"evt_123\",\"event\":\"payment.captured\"}";
        when(paymentService.handleRazorpayWebhook(eq(body), eq("bad-sig")))
                .thenThrow(new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid webhook signature."));

        mockMvc.perform(post("/webhooks/razorpay")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-Razorpay-Signature", "bad-sig")
                        .content(body))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Invalid webhook signature."))
                .andExpect(jsonPath("$.statusCode").value(401));
    }
}
