package com.bridgelabz.payledger.payment.service;

import com.bridgelabz.payledger.payment.PaymentDtos.CreateOrderRequest;
import com.bridgelabz.payledger.payment.PaymentDtos.CreateOrderResponse;
import com.bridgelabz.payledger.payment.PaymentDtos.TopupRequest;
import com.bridgelabz.payledger.payment.PaymentDtos.TopupResponse;
import com.bridgelabz.payledger.payment.PaymentDtos.WebhookResponse;
import org.springframework.security.core.Authentication;

public interface PaymentService {

    CreateOrderResponse createTopupOrder(CreateOrderRequest request, Authentication authentication);

    TopupResponse topupWallet(TopupRequest request, Authentication authentication);

    WebhookResponse handleRazorpayWebhook(String rawBody, String signatureHeader);
}
