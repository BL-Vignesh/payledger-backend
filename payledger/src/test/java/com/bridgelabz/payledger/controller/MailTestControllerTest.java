package com.bridgelabz.payledger.controller;

import com.bridgelabz.payledger.controller.MailTestController.TestOtpEmailRequest;
import com.bridgelabz.payledger.controller.MailTestController.TestOtpEmailResponse;
import com.bridgelabz.payledger.service.OtpEmailService;
import com.bridgelabz.payledger.service.OtpEmailService.EmailAsset;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class MailTestControllerTest {

    @Test
    void sendTestOtpEmailUsesProvidedValues() {
        OtpEmailService otpEmailService = mock(OtpEmailService.class);
        MailTestController controller = new MailTestController(otpEmailService);

        ResponseEntity<TestOtpEmailResponse> response = controller.sendTestOtpEmail(
                new TestOtpEmailRequest("anbu@payledger.in", "Anbarasu Annadurai", "991502", 300)
        );

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertNotNull(response.getBody());
        assertEquals("SENT", response.getBody().status());
        assertEquals("anbu@payledger.in", response.getBody().toEmail());
        assertEquals("Anbarasu Annadurai", response.getBody().userName());
        assertEquals("991502", response.getBody().otp());
        assertEquals(300, response.getBody().expiresInSeconds());
        verify(otpEmailService).sendEmailOtp("anbu@payledger.in", "Anbarasu Annadurai", "991502", 300);
    }

    @Test
    void sendTestOtpEmailAppliesDefaultsWhenOptionalFieldsBlank() {
        OtpEmailService otpEmailService = mock(OtpEmailService.class);
        MailTestController controller = new MailTestController(otpEmailService);

        ResponseEntity<TestOtpEmailResponse> response = controller.sendTestOtpEmail(
                new TestOtpEmailRequest("anbu@payledger.in", " ", null, null)
        );

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertNotNull(response.getBody());
        assertEquals("Customer", response.getBody().userName());
        assertEquals(6, response.getBody().otp().length());
        assertEquals(300, response.getBody().expiresInSeconds());
        verify(otpEmailService).sendEmailOtp("anbu@payledger.in", "Customer", response.getBody().otp(), 300);
    }

    @Test
    void getBrandLogoReturnsDbImageBytesAndContentType() {
        OtpEmailService otpEmailService = mock(OtpEmailService.class);
        byte[] expectedBytes = new byte[]{10, 20, 30};
        when(otpEmailService.getBrandLogoAsset()).thenReturn(new EmailAsset("image/png", expectedBytes));

        MailTestController controller = new MailTestController(otpEmailService);
        ResponseEntity<byte[]> response = controller.getBrandLogo();

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertEquals(MediaType.IMAGE_PNG, response.getHeaders().getContentType());
        assertArrayEquals(expectedBytes, response.getBody());
    }
}
