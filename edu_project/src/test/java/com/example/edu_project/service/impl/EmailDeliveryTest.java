package com.example.edu_project.service.impl;

import com.example.edu_project.common.exception.BusinessException;
import com.example.edu_project.service.auth.impl.EmailServiceImpl;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.regex.Pattern;

import static com.example.edu_project.service.auth.EmailService.VerificationType.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** 本地模拟 SMTP。验证码只从模拟收件箱读取，不查看服务内的验证码数据。 */
class EmailDeliveryTest {
    private static final String ADDRESS = "campus-test@example.org";
    private final JavaMailSender sender = mock(JavaMailSender.class);
    private final EmailServiceImpl mail = new EmailServiceImpl();
    private String code;

    @BeforeEach void configure() {
        ReflectionTestUtils.setField(mail, "mailSender", sender);
        ReflectionTestUtils.setField(mail, "fromEmail", "no-reply@example.org");
        ReflectionTestUtils.setField(mail, "expireMinutes", 5);
        ReflectionTestUtils.setField(mail, "sendIntervalSeconds", 60);
        ReflectionTestUtils.setField(mail, "maxVerifyAttempts", 3);
        when(sender.createMimeMessage()).thenAnswer(invocation -> new MimeMessage((Session) null));
        doThrow(new MailSendException("offline")).when(sender).send(any(MimeMessage.class));
        doAnswer(call -> {
            code = extract(call.getArgument(0));
            return null;
        }).when(sender).send(any(SimpleMailMessage.class));
    }

    @AfterEach void stop() { mail.destroy(); }

    private String extract(SimpleMailMessage message) {
        assertArrayEquals(new String[]{ADDRESS}, message.getTo());
        var matcher = Pattern.compile("验证码是: ([A-Z0-9]{6})").matcher(message.getText());
        assertTrue(matcher.find());
        return matcher.group(1);
    }

    @Test void failureDoesNotArmCodeOrBlockRetry() {
        doAnswer(call -> {
            code = extract(call.getArgument(0));
            throw new MailSendException("offline");
        }).when(sender).send(any(SimpleMailMessage.class));
        for (int i = 0; i < 11; i++) {
            assertEquals(500, assertThrows(BusinessException.class,
                    () -> mail.sendVerificationCode(ADDRESS, REGISTER)).getCode());
            assertThrows(BusinessException.class, () -> mail.verifyCode(ADDRESS, code, REGISTER));
        }
        doNothing().when(sender).send(any(SimpleMailMessage.class));
        assertTrue(mail.sendVerificationCode(ADDRESS, REGISTER));
    }

    @Test void purposeIsolationAndSingleUse() {
        assertTrue(mail.sendVerificationCode(ADDRESS, REGISTER));
        assertThrows(BusinessException.class, () -> mail.verifyCode(ADDRESS, code, PASSWORD_RESET));
        assertTrue(mail.verifyCode(ADDRESS, code, REGISTER));
        assertThrows(BusinessException.class, () -> mail.verifyCode(ADDRESS, code, REGISTER));
        assertEquals(429, assertThrows(BusinessException.class,
                () -> mail.sendVerificationCode(ADDRESS, REGISTER)).getCode());
    }

    @Test void thirdFailedCheckRetiresTheCode() {
        mail.sendVerificationCode(ADDRESS, PASSWORD_RESET);
        for (int i = 0; i < 3; i++) {
            assertThrows(BusinessException.class, () -> mail.verifyCode(ADDRESS, "wrong", PASSWORD_RESET));
        }
        assertThrows(BusinessException.class, () -> mail.verifyCode(ADDRESS, code, PASSWORD_RESET));
    }

    @Test void cannotUseOrResendBeforeDeliveryCompletes() {
        ReflectionTestUtils.setField(mail, "sendIntervalSeconds", 0);
        doAnswer(call -> {
            code = extract(call.getArgument(0));
            assertThrows(BusinessException.class, () -> mail.verifyCode(ADDRESS, code, REGISTER));
            assertEquals(429, assertThrows(BusinessException.class,
                    () -> mail.sendVerificationCode(ADDRESS, REGISTER)).getCode());
            return null;
        }).when(sender).send(any(SimpleMailMessage.class));
        assertTrue(mail.sendVerificationCode(ADDRESS, REGISTER));
        assertTrue(mail.verifyCode(ADDRESS, code, REGISTER));
    }
}
