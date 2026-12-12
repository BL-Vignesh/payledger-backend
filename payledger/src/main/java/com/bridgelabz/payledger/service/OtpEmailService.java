package com.bridgelabz.payledger.service;

import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mail.MailException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.util.HtmlUtils;

import java.io.IOException;
import java.io.UnsupportedEncodingException;
import java.nio.charset.StandardCharsets;
import java.util.Optional;

/**
 * Renders and sends PayLedger OTP verification emails (HTML + plain-text fallback).
 */
@Slf4j
@Service
public class OtpEmailService {

    private static final String TEMPLATE_PATH = "templates/email/otp-verification.html";
    private static final String LOGO_PATH = "templates/email/bridgelabz-logo.png";
    private static final String LOGO_ASSET_KEY = "bridgelabz-logo";
    private static final String SENDER_DISPLAY_NAME = "PayLedger Security";

    private final ObjectProvider<JavaMailSender> mailSenderProvider;
    private final ObjectProvider<JdbcClient> jdbcClientProvider;
    private final String fromAddress;
    private final String logoUrl;
    private final boolean exposeTestOtp;
    private final String htmlTemplate;
    private final byte[] fallbackLogoBytes;

    @Autowired
    public OtpEmailService(
            ObjectProvider<JavaMailSender> mailSenderProvider,
            ObjectProvider<JdbcClient> jdbcClientProvider,
            @Value("${app.mail.from:no-reply@payledger.in}") String fromAddress,
            @Value("${app.mail.logo-url:}") String logoUrl,
            @Value("${app.mail.expose-test-otp:false}") boolean exposeTestOtp) {
        this.mailSenderProvider = mailSenderProvider;
        this.jdbcClientProvider = jdbcClientProvider;
        this.fromAddress = fromAddress;
        this.logoUrl = logoUrl != null ? logoUrl.trim() : "";
        this.exposeTestOtp = exposeTestOtp;
        this.htmlTemplate = new String(loadResourceBytes(TEMPLATE_PATH), StandardCharsets.UTF_8);
        this.fallbackLogoBytes = loadResourceBytes(LOGO_PATH);
    }

    OtpEmailService(
            ObjectProvider<JavaMailSender> mailSenderProvider,
            String fromAddress,
            boolean exposeTestOtp) {
        this(mailSenderProvider, emptyJdbcProvider(), fromAddress, "", exposeTestOtp);
    }

    OtpEmailService(
            ObjectProvider<JavaMailSender> mailSenderProvider,
            ObjectProvider<JdbcClient> jdbcClientProvider,
            String fromAddress,
            boolean exposeTestOtp) {
        this(mailSenderProvider, jdbcClientProvider, fromAddress, "", exposeTestOtp);
    }

    public boolean isExposeTestOtp() {
        return exposeTestOtp;
    }

    public void sendEmailOtp(String toEmail, String userName, String otp, int expiresInSeconds) {
        sendEmail(toEmail, userName, otp, expiresInSeconds, "PayLedger Verification Code: " + otp);
    }

    public void sendPinVerificationOtp(
            String toEmail,
            String userName,
            String otp,
            int expiresInSeconds,
            String purposeLabel
    ) {
        String label = (purposeLabel != null && !purposeLabel.isBlank()) ? purposeLabel.trim() : "App PIN";
        sendEmail(toEmail, userName, otp, expiresInSeconds,
                "PayLedger " + label + " Verification Code: " + otp);
    }

    private void sendEmail(
            String toEmail,
            String userName,
            String otp,
            int expiresInSeconds,
            String subject
    ) {
        JavaMailSender mailSender = mailSenderProvider.getIfAvailable();
        if (mailSender == null) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "Email delivery is not configured on the backend.");
        }

        String displayName = (userName != null && !userName.isBlank()) ? userName.trim() : "Customer";
        int expiryMinutes = Math.max(1, expiresInSeconds / 60);

        String plainText = buildPlainText(displayName, otp, expiryMinutes);
        String htmlBody = buildHtmlBody(displayName, otp, expiryMinutes);

        try {
            MimeMessage mimeMessage = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(mimeMessage, true, StandardCharsets.UTF_8.name());
            try {
                helper.setFrom(fromAddress, SENDER_DISPLAY_NAME);
            } catch (UnsupportedEncodingException ex) {
                helper.setFrom(fromAddress);
            }
            helper.setTo(toEmail);
            helper.setSubject(subject);
            helper.setText(plainText, htmlBody);

            mailSender.send(mimeMessage);
        } catch (MessagingException | MailException ex) {
            log.error("Failed to send OTP email to {}: {}", toEmail, ex.getMessage());
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
                    "Could not send verification email. Check SMTP host credentials.");
        }
    }

    private String buildPlainText(String displayName, String otp, int expiryMinutes) {
        return """
                Hello %s,

                Your PayLedger email verification code is: %s

                This code expires in %d minutes.
                Security notice: Never share this code with anyone. PayLedger staff will never ask for your OTP, App PIN, or password.

                If you did not request this, please ignore this email.

                Powered by BridgeLabz
                """.formatted(displayName, otp, expiryMinutes);
    }

    private String buildHtmlBody(String displayName, String otp, int expiryMinutes) {
        return htmlTemplate
                .replace("{{BRAND_LOGO_HTML}}", buildBrandLogoHtml())
                .replace("{{USER_NAME}}", HtmlUtils.htmlEscape(displayName))
                .replace("{{OTP}}", HtmlUtils.htmlEscape(otp))
                .replace("{{EXPIRY_MINUTES}}", String.valueOf(expiryMinutes));
    }

    private String buildBrandLogoHtml() {
        if (!logoUrl.isBlank()) {
            return "<img src=\"" + HtmlUtils.htmlEscape(logoUrl)
                    + "\" alt=\"BridgeLabz\" width=\"72\" height=\"45\" style=\"display:block;border:0;outline:none;width:72px;height:45px;\" />";
        }
        return """
                <table role="presentation" cellspacing="0" cellpadding="0" border="0">
                  <tr>
                    <td align="center" style="line-height:1;">
                      <table role="presentation" cellspacing="0" cellpadding="0" border="0" style="margin:0 auto 2px auto;">
                        <tr>
                          <td style="padding:0 10px 0 6px;vertical-align:bottom;">
                            <span style="display:inline-block;width:6px;height:6px;border-radius:50%;background-color:#e86026;"></span>
                          </td>
                          <td style="padding:0 2px;vertical-align:bottom;">
                            <span style="display:inline-block;width:9px;height:9px;border-radius:50%;background-color:#748f2a;"></span>
                          </td>
                        </tr>
                      </table>
                      <table role="presentation" cellspacing="0" cellpadding="0" border="0" style="margin:0 auto 3px auto;">
                        <tr>
                          <td style="padding-right:2px;"><span style="display:inline-block;width:10px;height:6px;border-radius:6px 6px 0 0;background-color:#e86026;"></span></td>
                          <td style="padding-right:2px;"><span style="display:inline-block;width:12px;height:6px;border-radius:8px 8px 0 0;background-color:#2b7de9;"></span></td>
                          <td style="padding-right:2px;"><span style="display:inline-block;width:16px;height:8px;border-radius:10px 10px 0 0;background-color:#f4a61d;"></span></td>
                          <td><span style="display:inline-block;width:12px;height:8px;border-radius:8px 8px 0 0;background-color:#748f2a;"></span></td>
                        </tr>
                      </table>
                      <div style="font-family:Georgia,'Times New Roman',serif;font-size:18px;font-weight:700;line-height:1.1;color:#162b40;letter-spacing:-0.2px;">
                        BridgeLabz
                      </div>
                    </td>
                  </tr>
                </table>""";
    }

    public EmailAsset getBrandLogoAsset() {
        return resolveLogoAsset();
    }

    private EmailAsset resolveLogoAsset() {
        JdbcClient jdbcClient = jdbcClientProvider != null ? jdbcClientProvider.getIfAvailable() : null;
        if (jdbcClient != null) {
            try {
                Optional<EmailAsset> dbAsset = jdbcClient.sql("""
                                SELECT content_type, image_data
                                  FROM payledger.email_asset
                                 WHERE asset_key = :assetKey
                                """)
                        .param("assetKey", LOGO_ASSET_KEY)
                        .query((rs, rowNum) -> new EmailAsset(
                                rs.getString("content_type"),
                                rs.getBytes("image_data")
                        ))
                        .optional();
                if (dbAsset.isPresent() && dbAsset.get().bytes() != null && dbAsset.get().bytes().length > 0) {
                    return dbAsset.get();
                }
            } catch (DataAccessException ex) {
                log.warn("Could not load {} from payledger.email_asset, using classpath fallback: {}",
                        LOGO_ASSET_KEY, ex.getMessage());
            }
        }
        return new EmailAsset("image/png", fallbackLogoBytes);
    }

    private static ObjectProvider<JdbcClient> emptyJdbcProvider() {
        return new ObjectProvider<>() {
            @Override
            public JdbcClient getObject() {
                return null;
            }

            @Override
            public JdbcClient getObject(Object... args) {
                return null;
            }

            @Override
            public JdbcClient getIfAvailable() {
                return null;
            }

            @Override
            public JdbcClient getIfUnique() {
                return null;
            }
        };
    }

    public record EmailAsset(String contentType, byte[] bytes) {
    }

    private static byte[] loadResourceBytes(String path) {
        ClassPathResource resource = new ClassPathResource(path);
        try {
            return resource.getInputStream().readAllBytes();
        } catch (IOException ex) {
            throw new IllegalStateException("Could not load email resource: " + path, ex);
        }
    }
}
