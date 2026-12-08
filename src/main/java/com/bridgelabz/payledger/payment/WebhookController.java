package com.bridgelabz.payledger.payment;

import com.bridgelabz.payledger.payment.PaymentDtos.WebhookResponse;
import com.bridgelabz.payledger.payment.service.PaymentService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Public Razorpay webhook endpoint (signature-verified via {@code X-Razorpay-Signature}, no user JWT).
 */
@RestController
@RequestMapping("/webhooks")
public class WebhookController {

    private final PaymentService paymentService;

    public WebhookController(PaymentService paymentService) {
        this.paymentService = paymentService;
    }

    @PostMapping("/razorpay")
    public ResponseEntity<WebhookResponse> handleRazorpay(
            @RequestBody String rawBody,
            @RequestHeader(value = "X-Razorpay-Signature", required = false) String signature) {
        return ResponseEntity.ok(paymentService.handleRazorpayWebhook(rawBody, signature));
    }
}
