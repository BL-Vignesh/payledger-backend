package com.bridgelabz.payledger.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Razorpay gateway configuration bound from {@code app.razorpay.*}.
 * Keep {@code keySecret} and {@code webhookSecret} strictly server-side.
 */
@ConfigurationProperties(prefix = "app.razorpay")
public record RazorpayProperties(
        String baseUrl,
        String keyId,
        String keySecret,
        String webhookSecret
) {
}
