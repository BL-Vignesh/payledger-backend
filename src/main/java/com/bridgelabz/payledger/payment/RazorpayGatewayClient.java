package com.bridgelabz.payledger.payment;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Map;

/**
 * Client for Razorpay Test Mode REST API ({@code https://api.razorpay.com/v1}).
 * Falls back gracefully when {@code RAZORPAY_KEY_ID}/{@code RAZORPAY_KEY_SECRET} are not set.
 */
@Component
public class RazorpayGatewayClient {

    private static final ParameterizedTypeReference<Map<String, Object>> MAP_TYPE =
            new ParameterizedTypeReference<>() {};

    private final RestClient restClient;
    private final String keyId;
    private final String keySecret;

    public RazorpayGatewayClient(
            @Value("${payledger.gateway.razorpay.key-id:}") String keyId,
            @Value("${payledger.gateway.razorpay.key-secret:}") String keySecret) {
        this.keyId = keyId == null ? "" : keyId.trim();
        this.keySecret = keySecret == null ? "" : keySecret.trim();
        this.restClient = RestClient.builder()
                .baseUrl("https://api.razorpay.com/v1")
                .build();
    }

    public boolean isConfigured() {
        return !keyId.isEmpty() && !keySecret.isEmpty();
    }

    public String getKeyId() {
        return keyId;
    }

    /**
     * Calls Razorpay {@code POST /v1/orders} and returns the created {@code order_...} id.
     */
    public String createOrder(long amountPaise, String receipt) {
        if (!isConfigured()) {
            throw new IllegalStateException("Razorpay API keys are not configured.");
        }

        String basicAuth = Base64.getEncoder()
                .encodeToString((keyId + ":" + keySecret).getBytes(StandardCharsets.UTF_8));

        Map<String, Object> body = Map.of(
                "amount", amountPaise,
                "currency", "INR",
                "receipt", receipt
        );

        try {
            Map<String, Object> response = restClient.post()
                    .uri("/orders")
                    .header("Authorization", "Basic " + basicAuth)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .body(MAP_TYPE);

            if (response == null || !response.containsKey("id")) {
                throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
                        "Razorpay did not return an order id.");
            }
            return String.valueOf(response.get("id"));
        } catch (HttpClientErrorException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
                    "Razorpay order creation failed: " + ex.getStatusCode());
        }
    }

    /**
     * Verifies Razorpay Checkout's {@code razorpay_signature}
     * ({@code HMAC_SHA256(orderId + "|" + paymentId, keySecret)}).
     */
    public boolean verifyCheckoutSignature(String orderId, String paymentId, String signatureHex) {
        if (!isConfigured() || orderId == null || paymentId == null || signatureHex == null) {
            return false;
        }
        return verifyHmacSha256(orderId + "|" + paymentId, signatureHex, keySecret);
    }

    public static boolean verifyHmacSha256(String payload, String signatureHex, String secret) {
        if (payload == null || signatureHex == null || secret == null || secret.isEmpty()) {
            return false;
        }
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] expected = mac.doFinal(payload.getBytes(StandardCharsets.UTF_8));
            String expectedHex = HexFormat.of().formatHex(expected);
            return MessageDigest.isEqual(
                    expectedHex.getBytes(StandardCharsets.UTF_8),
                    signatureHex.trim().toLowerCase().getBytes(StandardCharsets.UTF_8));
        } catch (Exception ex) {
            return false;
        }
    }
}
