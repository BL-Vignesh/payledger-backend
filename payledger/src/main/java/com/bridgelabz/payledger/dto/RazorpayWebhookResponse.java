package com.bridgelabz.payledger.dto;

/**
 * Acknowledgement returned for signed Razorpay webhook deliveries.
 */
public record RazorpayWebhookResponse(
        String eventId,
        String eventType,
        boolean signatureVerified,
        boolean duplicateIgnored,
        String status,
        String message
) {
}
