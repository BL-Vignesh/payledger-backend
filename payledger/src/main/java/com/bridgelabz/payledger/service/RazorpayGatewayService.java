package com.bridgelabz.payledger.service;

import com.bridgelabz.payledger.config.RazorpayProperties;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Server-side Razorpay Test/Live Gateway client and HMAC-SHA256 signature verifier.
 * Secret keys are never exposed outside this service.
 */
@Service
public class RazorpayGatewayService {

    private static final String HMAC_SHA256 = "HmacSHA256";

    private final RazorpayProperties properties;
    private final RestClient restClient;

    @Autowired
    public RazorpayGatewayService(RazorpayProperties properties) {
        this(properties, RestClient.builder().build());
    }

    RazorpayGatewayService(RazorpayProperties properties, RestClient restClient) {
        this.properties = properties;
        this.restClient = restClient;
    }

    public String keyId() {
        requireConfiguredCredentials();
        return properties.keyId().trim();
    }

    /**
     * Creates an order on Razorpay ({@code POST /v1/orders}) for the given paise amount.
     */
    public RazorpayGatewayOrder createOrder(long amountPaise, String currency, String receipt, Map<String, String> notes) {
        requireConfiguredCredentials();
        String baseUrl = normalizeBaseUrl(properties.baseUrl());

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("amount", amountPaise);
        body.put("currency", currency);
        body.put("receipt", receipt);
        body.put("payment_capture", 1);
        if (notes != null && !notes.isEmpty()) {
            body.put("notes", notes);
        }

        Map<String, Object> response = restClient.post()
                .uri(baseUrl + "/orders")
                .header(HttpHeaders.AUTHORIZATION, basicAuthHeader())
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(new ParameterizedTypeReference<>() {
                });

        if (response == null || !(response.get("id") instanceof String orderId) || !StringUtils.hasText(orderId)) {
            throw new IllegalStateException("Razorpay did not return an order ID");
        }
        long returnedAmount = response.get("amount") instanceof Number n ? n.longValue() : amountPaise;
        String returnedCurrency = response.get("currency") instanceof String c ? c : currency;
        String returnedStatus = response.get("status") instanceof String s ? s : "created";
        return new RazorpayGatewayOrder(orderId, returnedAmount, returnedCurrency, returnedStatus);
    }

    /**
     * Verifies Razorpay Checkout signature: {@code hmac_sha256(orderId + "|" + paymentId, keySecret)}.
     */
    public boolean verifyPaymentSignature(String orderId, String paymentId, String signature) {
        if (!StringUtils.hasText(orderId) || !StringUtils.hasText(paymentId) || !StringUtils.hasText(signature)) {
            return false;
        }
        requireConfiguredCredentials();
        String expected = hmacSha256Hex(orderId.trim() + "|" + paymentId.trim(), properties.keySecret().trim());
        return MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8),
                signature.trim().toLowerCase().getBytes(StandardCharsets.UTF_8)
        );
    }

    /**
     * Ensures the Razorpay payment is captured on Razorpay's side ({@code captured} status)
     * so it appears in the Razorpay Dashboard Collected Amount, capturing {@code authorized} payments if needed.
     */
    public void ensurePaymentCaptured(String paymentId, long amountPaise, String currency) {
        requireConfiguredCredentials();
        String baseUrl = normalizeBaseUrl(properties.baseUrl());
        String authHeader = basicAuthHeader();

        Map<String, Object> payment = restClient.get()
                .uri(baseUrl + "/payments/{paymentId}", paymentId.trim())
                .header(HttpHeaders.AUTHORIZATION, authHeader)
                .retrieve()
                .body(new ParameterizedTypeReference<>() {
                });

        String status = payment != null && payment.get("status") instanceof String s ? s : "";
        if ("captured".equalsIgnoreCase(status)) {
            return;
        }
        if ("authorized".equalsIgnoreCase(status)) {
            Map<String, Object> captureBody = Map.of(
                    "amount", amountPaise,
                    "currency", StringUtils.hasText(currency) ? currency : "INR"
            );
            restClient.post()
                    .uri(baseUrl + "/payments/{paymentId}/capture", paymentId.trim())
                    .header(HttpHeaders.AUTHORIZATION, authHeader)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(captureBody)
                    .retrieve()
                    .toBodilessEntity();
            return;
        }
        throw new IllegalStateException("Unexpected Razorpay payment status: " + status);
    }

    /**
     * Verifies Razorpay webhook {@code X-Razorpay-Signature} against exact raw request body.
     */
    public boolean verifyWebhookSignature(String rawBody, String signature) {
        if (!StringUtils.hasText(rawBody) || !StringUtils.hasText(signature)) {
            return false;
        }
        String secret = StringUtils.hasText(properties.webhookSecret())
                ? properties.webhookSecret().trim()
                : properties.keySecret();
        if (!StringUtils.hasText(secret)) {
            return false;
        }
        String expected = hmacSha256Hex(rawBody, secret.trim());
        return MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8),
                signature.trim().toLowerCase().getBytes(StandardCharsets.UTF_8)
        );
    }

    private String basicAuthHeader() {
        return "Basic " + java.util.Base64.getEncoder().encodeToString(
                (properties.keyId().trim() + ":" + properties.keySecret().trim()).getBytes(StandardCharsets.UTF_8)
        );
    }

    public static String hmacSha256Hex(String payload, String secret) {
        try {
            Mac mac = Mac.getInstance(HMAC_SHA256);
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), HMAC_SHA256));
            byte[] digest = mac.doFinal(payload.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to compute Razorpay HMAC-SHA256 signature", ex);
        }
    }

    private void requireConfiguredCredentials() {
        if (!StringUtils.hasText(properties.keyId()) || !StringUtils.hasText(properties.keySecret())) {
            throw new IllegalStateException("Razorpay test credentials (app.razorpay.key-id / key-secret) are not configured");
        }
    }

    private static String normalizeBaseUrl(String baseUrl) {
        String value = StringUtils.hasText(baseUrl) ? baseUrl.trim() : "https://api.razorpay.com/v1";
        while (value.endsWith("/")) {
            value = value.substring(0, value.length() - 1);
        }
        return value;
    }

    public record RazorpayGatewayOrder(String orderId, long amountPaise, String currency, String status) {
    }
}
