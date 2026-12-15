package com.bridgelabz.payledger.service;

import com.twilio.exception.ApiException;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OtpSmsServiceTest {

    private static OtpSmsService newWhatsAppService(
            boolean enabled,
            String phoneNumberId,
            String accessToken,
            String templateName,
            boolean useAuthButton,
            boolean exposeTestOtp,
            OtpSmsService.WhatsAppMessageSender sender) {
        return new OtpSmsService(
                "whatsapp", exposeTestOtp, "+91",
                enabled, "v22.0", "https://graph.facebook.com",
                phoneNumberId, accessToken, templateName, "en_US", useAuthButton, sender,
                false, "", "", "", "", (to, from, mg, body) -> "SM1"
        );
    }

    private static OtpSmsService newTwilioService(
            boolean enabled,
            String fromNumber,
            String messagingServiceSid,
            boolean exposeTestOtp,
            OtpSmsService.TwilioMessageSender sender) {
        return new OtpSmsService(
                "twilio", exposeTestOtp, "+91",
                false, "v22.0", "https://graph.facebook.com",
                "", "", "payledger_otp", "en_US", true, (u, t, p) -> "wamid.1",
                enabled, "AC123", "token", fromNumber, messagingServiceSid, sender
        );
    }

    @Test
    void normalizeToE164_prependsPlus91ForIndianNumbers() {
        OtpSmsService service = newWhatsAppService(true, "12345", "tok", "payledger_otp", true, false, (u, t, p) -> "w1");

        assertThat(service.normalizeToE164("9876543210")).isEqualTo("+919876543210");
        assertThat(service.normalizeToE164("09876543210")).isEqualTo("+919876543210");
        assertThat(service.normalizeToE164("919876543210")).isEqualTo("+919876543210");
        assertThat(service.normalizeToE164("+91 98765-43210")).isEqualTo("+919876543210");
    }

    @Test
    void sendMobileOtp_dispatchesWhatsAppAuthTemplatePayload() {
        AtomicReference<String> capturedUrl = new AtomicReference<>();
        AtomicReference<String> capturedToken = new AtomicReference<>();
        AtomicReference<Map<String, Object>> capturedPayload = new AtomicReference<>();

        OtpSmsService service = newWhatsAppService(
                true, "555123456", "EAAG-test-token", "payledger_otp", true, false,
                (url, token, payload) -> {
                    capturedUrl.set(url);
                    capturedToken.set(token);
                    capturedPayload.set(payload);
                    return "wamid.HBgM";
                });

        service.sendMobileOtp("9876543210", "482910", 300);

        assertThat(capturedUrl.get()).isEqualTo("https://graph.facebook.com/v22.0/555123456/messages");
        assertThat(capturedToken.get()).isEqualTo("EAAG-test-token");
        assertThat(capturedPayload.get())
                .containsEntry("messaging_product", "whatsapp")
                .containsEntry("to", "919876543210")
                .containsEntry("type", "template");

        @SuppressWarnings("unchecked")
        Map<String, Object> template = (Map<String, Object>) capturedPayload.get().get("template");
        assertThat(template).containsEntry("name", "payledger_otp");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> components = (List<Map<String, Object>>) template.get("components");
        assertThat(components).hasSize(2);
    }

    @Test
    void sendMobileOtp_supportsHelloWorldSandboxTemplateWithoutComponents() {
        AtomicReference<Map<String, Object>> capturedPayload = new AtomicReference<>();

        OtpSmsService service = newWhatsAppService(
                true, "555123456", "EAAG-test-token", "hello_world", true, false,
                (url, token, payload) -> {
                    capturedPayload.set(payload);
                    return "wamid.HW";
                });

        service.sendMobileOtp("9876543210", "482910", 300);

        @SuppressWarnings("unchecked")
        Map<String, Object> template = (Map<String, Object>) capturedPayload.get().get("template");
        assertThat(template).containsEntry("name", "hello_world");
        assertThat(template).doesNotContainKey("components");
    }

    @Test
    void sendMobileOtp_throws503WhenWhatsAppDisabledAndTestOtpNotExposed() {
        OtpSmsService service = newWhatsAppService(false, "", "", "payledger_otp", true, false, (u, t, p) -> "w1");

        assertThatThrownBy(() -> service.sendMobileOtp("9876543210", "123456", 300))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode())
                        .isEqualTo(HttpStatus.SERVICE_UNAVAILABLE));
    }

    @Test
    void sendMobileOtp_skipsWhatsAppWhenTestOtpExposed() {
        OtpSmsService service = newWhatsAppService(false, "", "", "payledger_otp", true, true, (u, t, p) -> {
            throw new AssertionError("Should not invoke WhatsApp when disabled in test OTP mode");
        });

        service.sendMobileOtp("9876543210", "123456", 300);
    }

    @Test
    void sendMobileOtp_throws502OnWhatsAppGraphApiError() {
        OtpSmsService service = newWhatsAppService(
                true, "555123456", "bad-token", "payledger_otp", true, false,
                (url, token, payload) -> {
                    throw new RestClientResponseException(
                            "Unauthorized", 401, "Unauthorized",
                            HttpHeaders.EMPTY, "{\"error\":{\"message\":\"Invalid OAuth access token\"}}".getBytes(StandardCharsets.UTF_8),
                            StandardCharsets.UTF_8);
                });

        assertThatThrownBy(() -> service.sendMobileOtp("9876543210", "123456", 300))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode())
                        .isEqualTo(HttpStatus.BAD_GATEWAY));
    }

    @Test
    void sendMobileOtp_dispatchesViaTwilioMessagingServiceSidOrFromNumber() {
        AtomicReference<String> capturedMg = new AtomicReference<>();
        OtpSmsService mgService = newTwilioService(true, "", "MG999", false, (to, from, mg, body) -> {
            capturedMg.set(mg);
            return "SM123";
        });
        mgService.sendMobileOtp("9876543210", "482910", 300);
        assertThat(capturedMg.get()).isEqualTo("MG999");

        AtomicReference<String> capturedFrom = new AtomicReference<>();
        OtpSmsService fromService = newTwilioService(true, "+15005550006", "", false, (to, from, mg, body) -> {
            capturedFrom.set(from);
            return "SM456";
        });
        fromService.sendMobileOtp("9876543210", "654321", 300);
        assertThat(capturedFrom.get()).isEqualTo("+15005550006");
    }

    @Test
    void sendMobileOtp_throws502OnTwilioApiException() {
        OtpSmsService service = newTwilioService(true, "+15005550006", "", false, (to, from, mg, body) -> {
            throw new ApiException("Unverified number", 400);
        });

        assertThatThrownBy(() -> service.sendMobileOtp("9876543210", "123456", 300))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode())
                        .isEqualTo(HttpStatus.BAD_GATEWAY));
    }
}
