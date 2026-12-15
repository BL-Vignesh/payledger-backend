package com.bridgelabz.payledger.service;

import com.twilio.Twilio;
import com.twilio.exception.ApiException;
import com.twilio.exception.TwilioException;
import com.twilio.rest.api.v2010.account.Message;
import com.twilio.type.PhoneNumber;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Dispatches PayLedger mobile OTP verification messages via Meta WhatsApp Cloud API or Twilio.
 */
@Slf4j
@Service
public class OtpSmsService {

    private static final Pattern E164_PATTERN = Pattern.compile("^\\+[1-9]\\d{7,14}$");
    private static final Pattern TEN_DIGIT_INDIA_PATTERN = Pattern.compile("^\\d{10}$");
    private static final Pattern LEADING_ZERO_INDIA_PATTERN = Pattern.compile("^0\\d{10}$");
    private static final Pattern TWELVE_DIGIT_INDIA_PATTERN = Pattern.compile("^91\\d{10}$");

    @FunctionalInterface
    interface TwilioMessageSender {
        String send(String toE164, String fromNumber, String messagingServiceSid, String body);
    }

    @FunctionalInterface
    interface WhatsAppMessageSender {
        String send(String url, String accessToken, Map<String, Object> payload);
    }

    private final String provider;
    private final boolean exposeTestOtp;
    private final String defaultCountryCode;

    private final boolean whatsappEnabled;
    private final String whatsappApiVersion;
    private final String whatsappBaseUrl;
    private final String whatsappPhoneNumberId;
    private final String whatsappAccessToken;
    private final String whatsappTemplateName;
    private final String whatsappTemplateLanguage;
    private final boolean whatsappUseAuthTemplateButton;
    private final WhatsAppMessageSender whatsAppMessageSender;

    private final boolean twilioEnabled;
    private final String accountSid;
    private final String authToken;
    private final String fromNumber;
    private final String messagingServiceSid;
    private final TwilioMessageSender twilioMessageSender;

    @Autowired
    public OtpSmsService(
            @Value("${app.sms.provider:whatsapp}") String provider,
            @Value("${app.sms.expose-test-otp:false}") boolean exposeTestOtp,
            @Value("${app.sms.default-country-code:+91}") String defaultCountryCode,
            @Value("${app.sms.whatsapp.enabled:false}") boolean whatsappEnabled,
            @Value("${app.sms.whatsapp.api-version:v22.0}") String whatsappApiVersion,
            @Value("${app.sms.whatsapp.base-url:https://graph.facebook.com}") String whatsappBaseUrl,
            @Value("${app.sms.whatsapp.phone-number-id:}") String whatsappPhoneNumberId,
            @Value("${app.sms.whatsapp.access-token:}") String whatsappAccessToken,
            @Value("${app.sms.whatsapp.template-name:payledger_otp}") String whatsappTemplateName,
            @Value("${app.sms.whatsapp.template-language:en_US}") String whatsappTemplateLanguage,
            @Value("${app.sms.whatsapp.use-auth-template-button:true}") boolean whatsappUseAuthTemplateButton,
            @Value("${app.sms.twilio.enabled:false}") boolean twilioEnabled,
            @Value("${app.sms.twilio.account-sid:}") String accountSid,
            @Value("${app.sms.twilio.auth-token:}") String authToken,
            @Value("${app.sms.twilio.from-number:}") String fromNumber,
            @Value("${app.sms.twilio.messaging-service-sid:}") String messagingServiceSid) {
        this(
                provider,
                exposeTestOtp,
                defaultCountryCode,
                whatsappEnabled,
                whatsappApiVersion,
                whatsappBaseUrl,
                whatsappPhoneNumberId,
                whatsappAccessToken,
                whatsappTemplateName,
                whatsappTemplateLanguage,
                whatsappUseAuthTemplateButton,
                createRestClientWhatsAppSender(),
                twilioEnabled,
                accountSid,
                authToken,
                fromNumber,
                messagingServiceSid,
                (toE164, from, serviceSid, body) -> {
                    Message message = (serviceSid != null && !serviceSid.isBlank())
                            ? Message.creator(new PhoneNumber(toE164), serviceSid, body).create()
                            : Message.creator(new PhoneNumber(toE164), new PhoneNumber(from), body).create();
                    return message.getSid();
                }
        );
    }

    OtpSmsService(
            String provider,
            boolean exposeTestOtp,
            String defaultCountryCode,
            boolean whatsappEnabled,
            String whatsappApiVersion,
            String whatsappBaseUrl,
            String whatsappPhoneNumberId,
            String whatsappAccessToken,
            String whatsappTemplateName,
            String whatsappTemplateLanguage,
            boolean whatsappUseAuthTemplateButton,
            WhatsAppMessageSender whatsAppMessageSender,
            boolean twilioEnabled,
            String accountSid,
            String authToken,
            String fromNumber,
            String messagingServiceSid,
            TwilioMessageSender twilioMessageSender) {
        this.provider = provider != null ? provider.trim().toLowerCase(Locale.ROOT) : "whatsapp";
        this.exposeTestOtp = exposeTestOtp;
        this.defaultCountryCode = normalizeCountryCode(defaultCountryCode);

        this.whatsappEnabled = whatsappEnabled;
        this.whatsappApiVersion = trimOrDefault(whatsappApiVersion, "v22.0");
        this.whatsappBaseUrl = stripTrailingSlash(trimOrDefault(whatsappBaseUrl, "https://graph.facebook.com"));
        this.whatsappPhoneNumberId = trimOrEmpty(whatsappPhoneNumberId);
        this.whatsappAccessToken = trimOrEmpty(whatsappAccessToken);
        this.whatsappTemplateName = trimOrDefault(whatsappTemplateName, "payledger_otp");
        this.whatsappTemplateLanguage = trimOrDefault(whatsappTemplateLanguage, "en_US");
        this.whatsappUseAuthTemplateButton = whatsappUseAuthTemplateButton;
        this.whatsAppMessageSender = whatsAppMessageSender;

        this.twilioEnabled = twilioEnabled;
        this.accountSid = trimOrEmpty(accountSid);
        this.authToken = trimOrEmpty(authToken);
        this.fromNumber = trimOrEmpty(fromNumber);
        this.messagingServiceSid = trimOrEmpty(messagingServiceSid);
        this.twilioMessageSender = twilioMessageSender;
    }

    private static WhatsAppMessageSender createRestClientWhatsAppSender() {
        RestClient restClient = RestClient.create();
        return (url, accessToken, payload) -> {
            Map<?, ?> response = restClient.post()
                    .uri(url)
                    .contentType(MediaType.APPLICATION_JSON)
                    .header("Authorization", "Bearer " + accessToken)
                    .body(payload)
                    .retrieve()
                    .body(Map.class);
            if (response != null && response.get("messages") instanceof List<?> messages && !messages.isEmpty()) {
                Object first = messages.getFirst();
                if (first instanceof Map<?, ?> msgMap && msgMap.get("id") != null) {
                    return msgMap.get("id").toString();
                }
            }
            return "wa-accepted";
        };
    }

    @PostConstruct
    void initProviders() {
        if ("twilio".equals(provider)) {
            if (isTwilioConfigured()) {
                Twilio.init(accountSid, authToken);
                String senderInfo = !messagingServiceSid.isBlank()
                        ? "messagingServiceSid=" + maskId(messagingServiceSid)
                        : "fromNumber=" + maskPhone(fromNumber);
                log.info("Twilio SMS client initialized ({})", senderInfo);
            } else {
                log.info("Twilio SMS delivery is disabled or not configured (twilio.enabled={}).", twilioEnabled);
            }
            return;
        }

        if (isWhatsAppConfigured()) {
            log.info("Meta WhatsApp Cloud API initialized (phoneNumberId={}, template={})",
                    maskId(whatsappPhoneNumberId), whatsappTemplateName);
        } else {
            log.info("Meta WhatsApp Cloud API is disabled or not configured (whatsapp.enabled={}).", whatsappEnabled);
        }
    }

    public boolean isExposeTestOtp() {
        return exposeTestOtp;
    }

    public void sendMobileOtp(String rawMobile, String otp, int expiresInSeconds) {
        String toE164 = normalizeToE164(rawMobile);

        if ("twilio".equals(provider)) {
            sendViaTwilio(toE164, otp, expiresInSeconds);
            return;
        }
        sendViaWhatsApp(toE164, otp);
    }

    private void sendViaWhatsApp(String toE164, String otp) {
        if (!isWhatsAppConfigured()) {
            if (exposeTestOtp) {
                log.warn("WhatsApp Cloud API is not configured; skipping OTP dispatch for {} (test OTP mode).",
                        maskPhone(toE164));
                return;
            }
            throw new ResponseStatusException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "WhatsApp OTP delivery is not configured on the backend."
            );
        }

        String recipientDigits = toE164.startsWith("+") ? toE164.substring(1) : toE164;
        String url = whatsappBaseUrl + "/" + whatsappApiVersion + "/" + whatsappPhoneNumberId + "/messages";
        Map<String, Object> payload = buildWhatsAppPayload(recipientDigits, otp);

        try {
            String messageId = whatsAppMessageSender.send(url, whatsappAccessToken, payload);
            log.info("WhatsApp OTP message queued (id={}, to={}, template={})",
                    messageId, maskPhone(toE164), whatsappTemplateName);
        } catch (RestClientResponseException ex) {
            log.error("Meta WhatsApp API error sending OTP to {} (status={}): {}",
                    maskPhone(toE164), ex.getStatusCode(), ex.getResponseBodyAsString());
            throw new ResponseStatusException(
                    HttpStatus.BAD_GATEWAY,
                    "Could not send verification OTP via WhatsApp. Check Meta Cloud API token, template, and recipient.",
                    ex
            );
        } catch (RestClientException ex) {
            log.error("WhatsApp Cloud API connection error sending OTP to {}: {}",
                    maskPhone(toE164), ex.getMessage(), ex);
            throw new ResponseStatusException(
                    HttpStatus.BAD_GATEWAY,
                    "Could not reach Meta WhatsApp Cloud API.",
                    ex
            );
        }
    }

    Map<String, Object> buildWhatsAppPayload(String recipientDigits, String otp) {
        Map<String, Object> template = new LinkedHashMap<>();
        template.put("name", whatsappTemplateName);
        template.put("language", Map.of("code", whatsappTemplateLanguage));

        if (!"hello_world".equalsIgnoreCase(whatsappTemplateName)) {
            List<Map<String, Object>> components = new ArrayList<>();
            components.add(Map.of(
                    "type", "body",
                    "parameters", List.of(Map.of("type", "text", "text", otp))
            ));
            if (whatsappUseAuthTemplateButton) {
                components.add(Map.of(
                        "type", "button",
                        "sub_type", "url",
                        "index", "0",
                        "parameters", List.of(Map.of("type", "text", "text", otp))
                ));
            }
            template.put("components", components);
        }

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("messaging_product", "whatsapp");
        payload.put("recipient_type", "individual");
        payload.put("to", recipientDigits);
        payload.put("type", "template");
        payload.put("template", template);
        return payload;
    }

    private void sendViaTwilio(String toE164, String otp, int expiresInSeconds) {
        if (!isTwilioConfigured()) {
            if (exposeTestOtp) {
                log.warn("Twilio is not configured; skipping SMS dispatch for {} (test OTP mode).", maskPhone(toE164));
                return;
            }
            throw new ResponseStatusException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "SMS delivery is not configured on the backend."
            );
        }

        int expiryMinutes = Math.max(1, expiresInSeconds / 60);
        String body = "Your PayLedger verification OTP is " + otp
                + ". Valid for " + expiryMinutes + " minutes. Do not share this code with anyone.";

        try {
            String messageSid = twilioMessageSender.send(toE164, fromNumber, messagingServiceSid, body);
            log.info("Twilio OTP SMS queued (sid={}, to={})", messageSid, maskPhone(toE164));
        } catch (ApiException ex) {
            log.error("Twilio API error sending OTP SMS to {} (code={}, status={}): {}",
                    maskPhone(toE164), ex.getCode(), ex.getStatusCode(), ex.getMessage());
            throw new ResponseStatusException(
                    HttpStatus.BAD_GATEWAY,
                    "Could not send verification SMS. Check Twilio configuration and destination number.",
                    ex
            );
        } catch (TwilioException ex) {
            log.error("Twilio client error sending OTP SMS to {}: {}", maskPhone(toE164), ex.getMessage(), ex);
            throw new ResponseStatusException(
                    HttpStatus.BAD_GATEWAY,
                    "Could not send verification SMS via Twilio.",
                    ex
            );
        }
    }

    String normalizeToE164(String rawMobile) {
        if (rawMobile == null || rawMobile.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "No mobile number on profile.");
        }
        String cleaned = rawMobile.replaceAll("[\\s\\-().]", "");
        if (E164_PATTERN.matcher(cleaned).matches()) {
            return cleaned;
        }
        if (TEN_DIGIT_INDIA_PATTERN.matcher(cleaned).matches()) {
            return defaultCountryCode + cleaned;
        }
        if (LEADING_ZERO_INDIA_PATTERN.matcher(cleaned).matches()) {
            return defaultCountryCode + cleaned.substring(1);
        }
        if (TWELVE_DIGIT_INDIA_PATTERN.matcher(cleaned).matches()) {
            return "+" + cleaned;
        }
        throw new ResponseStatusException(
                HttpStatus.BAD_REQUEST,
                "Invalid mobile number format. Expected 10-digit Indian mobile or E.164 format (+91...)."
        );
    }

    private boolean isWhatsAppConfigured() {
        return whatsappEnabled
                && !whatsappPhoneNumberId.isBlank()
                && !whatsappAccessToken.isBlank()
                && !whatsappTemplateName.isBlank();
    }

    private boolean isTwilioConfigured() {
        boolean hasSender = !messagingServiceSid.isBlank() || !fromNumber.isBlank();
        return twilioEnabled
                && !accountSid.isBlank()
                && !authToken.isBlank()
                && hasSender;
    }

    private static String normalizeCountryCode(String code) {
        if (code == null || code.isBlank()) {
            return "+91";
        }
        String trimmed = code.trim();
        return trimmed.startsWith("+") ? trimmed : "+" + trimmed;
    }

    private static String trimOrEmpty(String value) {
        return value != null ? value.trim() : "";
    }

    private static String trimOrDefault(String value, String fallback) {
        return (value != null && !value.isBlank()) ? value.trim() : fallback;
    }

    private static String stripTrailingSlash(String value) {
        return value.endsWith("/") ? value.substring(0, value.length() - 1) : value;
    }

    private static String maskPhone(String e164) {
        if (e164.length() <= 6) {
            return e164;
        }
        return e164.substring(0, 4) + "*****" + e164.substring(e164.length() - 3);
    }

    private static String maskId(String id) {
        if (id.length() <= 8) {
            return "****";
        }
        return id.substring(0, 4) + "..." + id.substring(id.length() - 4);
    }
}
