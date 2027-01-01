package com.liu.knbatch.tasklet;

import com.liu.knbatch.config.BatchMailInfo;
import com.liu.knbatch.dao.BatchMailConfigDao;
import com.liu.knbatch.dao.KNDB4000Dao;
import com.liu.knbatch.service.SimpleEmailService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.batch.core.scope.context.ChunkContext;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDate;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * KNDB4000Tasklet 老师邮件内容测试
 */
class KNDB4000TaskletTest {

    @Test
    @DisplayName("老师的邮件里，YYYY 换成当前年份")
    void yearInUserMail() throws Exception {
        BatchMailConfigDao mailDao = mock(BatchMailConfigDao.class);
        SimpleEmailService emailService = mock(SimpleEmailService.class);

        BatchMailInfo mailInfo = mock(BatchMailInfo.class);
        when(mailInfo.getEmailFrom()).thenReturn("from");
        when(mailInfo.getMailToDevloper()).thenReturn("developer");
        when(mailInfo.getEmailToUser()).thenReturn("teacher");
        when(mailInfo.getMailContentForUser()).thenReturn("YYYY 年度的每周课程表已成功生成。");
        when(mailDao.selectMailInfo("KNDB4000")).thenReturn(mailInfo);

        KNDB4000Tasklet tasklet = new KNDB4000Tasklet();
        ReflectionTestUtils.setField(tasklet, "kndb4000Dao", mock(KNDB4000Dao.class));
        ReflectionTestUtils.setField(tasklet, "mailDao", mailDao);
        ReflectionTestUtils.setField(tasklet, "emailService", emailService);

        tasklet.execute(null, mock(ChunkContext.class, RETURNS_DEEP_STUBS));

        verify(emailService).sendBatchNotification(eq("from"), eq("teacher"), eq("KNDB4000"), anyString(), eq(true),
                eq(LocalDate.now().getYear() + " 年度的每周课程表已成功生成。"));
    }
}
