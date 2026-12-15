package com.bridgelabz.payledger.service;

import com.bridgelabz.payledger.service.OtpEmailService.EmailAsset;
import jakarta.mail.Multipart;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.web.server.ResponseStatusException;

import java.util.Optional;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class OtpEmailServiceTest {

    @Test
    @SuppressWarnings("unchecked")
    void sendEmailOtpRendersHtmlAndPlainTextWithEscapedName() throws Exception {
        JavaMailSender mailSender = mock(JavaMailSender.class);
        MimeMessage mimeMessage = new MimeMessage(Session.getInstance(new Properties()));
        when(mailSender.createMimeMessage()).thenReturn(mimeMessage);

        ObjectProvider<JavaMailSender> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(mailSender);

        OtpEmailService service = new OtpEmailService(provider, "no-reply@payledger.in", false);
        service.sendEmailOtp("anbu@payledger.in", "Anbarasu <Admin>", "991502", 300);

        verify(mailSender).send(mimeMessage);
        assertEquals("PayLedger Verification Code: 991502", mimeMessage.getSubject());

        mimeMessage.saveChanges();
        assertFalse(hasImagePart(mimeMessage.getContent()));

        String plainBody = extractPartByMimeType(mimeMessage.getContent(), "text/plain");
        String htmlBody = extractPartByMimeType(mimeMessage.getContent(), "text/html");
        assertTrue(plainBody.contains("991502"));
        assertTrue(plainBody.contains("Powered by BridgeLabz"));
        assertTrue(htmlBody.contains("991502"));
        assertTrue(htmlBody.contains("Anbarasu &lt;Admin&gt;"));
        assertTrue(htmlBody.contains("Expires in 5 minutes"));
        assertTrue(htmlBody.contains("Powered by BridgeLabz"));
        assertTrue(htmlBody.contains("BridgeLabz"));
        assertFalse(htmlBody.contains("cid:"));
        assertTrue(htmlBody.indexOf("BridgeLabz") < htmlBody.indexOf("Account Security &amp; Email Verification"));
        assertFalse(htmlBody.contains("<Admin>"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void sendEmailOtpUsesConfiguredPublicLogoUrlWithoutAttachment() throws Exception {
        JavaMailSender mailSender = mock(JavaMailSender.class);
        MimeMessage mimeMessage = new MimeMessage(Session.getInstance(new Properties()));
        when(mailSender.createMimeMessage()).thenReturn(mimeMessage);

        ObjectProvider<JavaMailSender> mailProvider = mock(ObjectProvider.class);
        when(mailProvider.getIfAvailable()).thenReturn(mailSender);

        OtpEmailService service = new OtpEmailService(
                mailProvider, null, "no-reply@payledger.in", "https://cdn.payledger.in/bridgelabz.png", false);
        service.sendEmailOtp("anbu@payledger.in", "Anbu", "123456", 300);

        verify(mailSender).send(mimeMessage);
        mimeMessage.saveChanges();
        assertFalse(hasImagePart(mimeMessage.getContent()));
        String htmlBody = extractPartByMimeType(mimeMessage.getContent(), "text/html");
        assertTrue(htmlBody.contains("<img src=\"https://cdn.payledger.in/bridgelabz.png\""));
    }

    @Test
    @SuppressWarnings("unchecked")
    void getBrandLogoAssetLoadsFromDatabaseWhenAvailable() throws Exception {
        ObjectProvider<JavaMailSender> mailProvider = mock(ObjectProvider.class);

        byte[] dbLogoBytes = new byte[]{1, 2, 3, 4};
        JdbcClient jdbcClient = mock(JdbcClient.class);
        JdbcClient.StatementSpec statementSpec = mock(JdbcClient.StatementSpec.class);
        JdbcClient.MappedQuerySpec<Object> querySpec = mock(JdbcClient.MappedQuerySpec.class);

        when(jdbcClient.sql(anyString())).thenReturn(statementSpec);
        when(statementSpec.param(anyString(), any())).thenReturn(statementSpec);
        when(statementSpec.query(any(RowMapper.class))).thenAnswer(inv -> {
            RowMapper<?> mapper = inv.getArgument(0);
            java.sql.ResultSet rs = mock(java.sql.ResultSet.class);
            when(rs.getString("content_type")).thenReturn("image/png");
            when(rs.getBytes("image_data")).thenReturn(dbLogoBytes);
            Object mapped = mapper.mapRow(rs, 0);
            when(querySpec.optional()).thenReturn(Optional.of(mapped));
            return querySpec;
        });

        ObjectProvider<JdbcClient> jdbcProvider = mock(ObjectProvider.class);
        when(jdbcProvider.getIfAvailable()).thenReturn(jdbcClient);

        OtpEmailService service = new OtpEmailService(mailProvider, jdbcProvider, "no-reply@payledger.in", false);
        EmailAsset asset = service.getBrandLogoAsset();

        assertEquals("image/png", asset.contentType());
        assertArrayEquals(dbLogoBytes, asset.bytes());
    }

    @Test
    @SuppressWarnings("unchecked")
    void sendEmailOtpThrowsServiceUnavailableWhenMailSenderMissing() {
        ObjectProvider<JavaMailSender> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(null);

        OtpEmailService service = new OtpEmailService(provider, "no-reply@payledger.in", false);
        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> service.sendEmailOtp("anbu@payledger.in", "Anbu", "123456", 300));
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, ex.getStatusCode());
    }

    @Test
    @SuppressWarnings("unchecked")
    void sendEmailOtpThrowsBadGatewayOnMailException() {
        JavaMailSender mailSender = mock(JavaMailSender.class);
        MimeMessage mimeMessage = new MimeMessage(Session.getInstance(new Properties()));
        when(mailSender.createMimeMessage()).thenReturn(mimeMessage);
        doThrow(new MailSendException("SMTP down")).when(mailSender).send(any(MimeMessage.class));

        ObjectProvider<JavaMailSender> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(mailSender);

        OtpEmailService service = new OtpEmailService(provider, "no-reply@payledger.in", false);
        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> service.sendEmailOtp("anbu@payledger.in", "Anbu", "123456", 300));
        assertEquals(HttpStatus.BAD_GATEWAY, ex.getStatusCode());
    }

    private static String extractPartByMimeType(Object content, String mimeType) throws Exception {
        if (content instanceof Multipart multipart) {
            for (int i = 0; i < multipart.getCount(); i++) {
                var part = multipart.getBodyPart(i);
                if (part.isMimeType(mimeType)) {
                    return String.valueOf(part.getContent());
                }
                String nested = extractPartByMimeType(part.getContent(), mimeType);
                if (!nested.isEmpty()) {
                    return nested;
                }
            }
        }
        return "";
    }

    private static boolean hasImagePart(Object content) throws Exception {
        if (content instanceof Multipart multipart) {
            for (int i = 0; i < multipart.getCount(); i++) {
                var part = multipart.getBodyPart(i);
                if (part.isMimeType("image/*")) {
                    return true;
                }
                if (hasImagePart(part.getContent())) {
                    return true;
                }
            }
        }
        return false;
    }
}
