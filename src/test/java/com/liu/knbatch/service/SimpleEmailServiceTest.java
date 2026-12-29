package com.liu.knbatch.service;

import com.liu.knbatch.config.DeployEnvironment;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * SimpleEmailService 执行状态的显示测试
 */
class SimpleEmailServiceTest {

    @ParameterizedTest(name = "{0} → {1}")
    @DisplayName("生产环境以外，标题里写环境名；正文都写环境名")
    @CsvSource({
            "production, [KNBatch] JOB 执行成功, production",
            "'测试环境 ', [KNBatch-测试环境] JOB 执行成功, 测试环境"
    })
    void environment(String environment, String subject, String bodyEnvironment) {
        JavaMailSender mailSender = mock(JavaMailSender.class);
        SimpleEmailService service = new SimpleEmailService();
        ReflectionTestUtils.setField(service, "mailSender", mailSender);
        ReflectionTestUtils.setField(service, "sendOnSuccess", true);
        ReflectionTestUtils.setField(service, "deployEnvironment", new DeployEnvironment(environment));

        service.sendBatchNotification("from@example.com", "to@example.com", "JOB", "说明", true, "日志");

        ArgumentCaptor<SimpleMailMessage> mail = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(mailSender).send(mail.capture());
        assertEquals(subject, mail.getValue().getSubject());
        assertTrue(mail.getValue().getText().contains("系统环境: " + bodyEnvironment + "\n"), mail.getValue().getText());
    }

    @ParameterizedTest(name = "success={0} statusText={1} → {2}")
    @DisplayName("没有指定状态时显示成功或失败，指定时用指定的状态")
    @CsvSource(nullValues = "null", value = {
            "true, null, [KNBatch] JOB 执行成功, 成功",
            "false, null, [KNBatch] JOB 执行失败, 失败",
            "true, 停课（年末年初不排课）, [KNBatch] JOB 停课（年末年初不排课）, 停课（年末年初不排课）"
    })
    void status(boolean success, String statusText, String subject, String bodyStatus) {
        JavaMailSender mailSender = mock(JavaMailSender.class);
        SimpleEmailService service = new SimpleEmailService();
        ReflectionTestUtils.setField(service, "mailSender", mailSender);
        ReflectionTestUtils.setField(service, "sendOnSuccess", true);
        ReflectionTestUtils.setField(service, "sendOnFailure", true);
        ReflectionTestUtils.setField(service, "deployEnvironment", new DeployEnvironment("生产环境"));

        service.sendBatchNotification("from@example.com", "to@example.com", "JOB", "说明", success, "日志", null, statusText);

        ArgumentCaptor<SimpleMailMessage> mail = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(mailSender).send(mail.capture());
        assertEquals(subject, mail.getValue().getSubject());
        assertTrue(mail.getValue().getText().contains("执行状态: " + bodyStatus + "\n"));
    }
}
