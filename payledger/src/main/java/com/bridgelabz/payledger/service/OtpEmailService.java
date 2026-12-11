package com.bridgelabz.payledger.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Slf4j
@Service
public class OtpEmailService {

    private final ObjectProvider<JavaMailSender> mailSenderProvider;
    private final String fromAddress;
    private final boolean exposeTestOtp;

    public OtpEmailService(
            ObjectProvider<JavaMailSender> mailSenderProvider,
            @Value("${app.mail.from:no-reply@payledger.in}") String fromAddress,
            @Value("${app.mail.expose-test-otp:false}") boolean exposeTestOtp) {
        this.mailSenderProvider = mailSenderProvider;
        this.fromAddress = fromAddress;
        this.exposeTestOtp = exposeTestOtp;
    }

    public boolean isExposeTestOtp() {
        return exposeTestOtp;
    }

    public void sendEmailOtp(String toEmail, String userName, String otp, int expiresInSeconds) {
        JavaMailSender mailSender = mailSenderProvider.getIfAvailable();
        if (mailSender == null) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "Email delivery is not configured on the backend.");
        }

        String displayName = (userName != null && !userName.isBlank()) ? userName.trim() : "Customer";
        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(fromAddress);
        message.setTo(toEmail);
        message.setSubject("PayLedger Email Verification OTP");
        message.setText("""
                Hello %s,

                Your PayLedger email verification OTP is: %s

                This code expires in %d minutes. If you did not request this, please ignore this email.
                """.formatted(displayName, otp, Math.max(1, expiresInSeconds / 60)));

        try {
            mailSender.send(message);
        } catch (MailException ex) {
            log.error("Failed to send OTP email to {}: {}", toEmail, ex.getMessage());
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
                    "Could not send verification email. Check SMTP host credentials.");
        }
    }
}
