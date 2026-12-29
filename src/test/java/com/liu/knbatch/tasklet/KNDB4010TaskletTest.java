package com.liu.knbatch.tasklet;

import com.liu.knbatch.config.BatchJobInfo;
import com.liu.knbatch.config.BatchMailInfo;
import com.liu.knbatch.dao.BatchJobConfigDao;
import com.liu.knbatch.dao.BatchMailConfigDao;
import com.liu.knbatch.dao.KNDB4010Dao;
import com.liu.knbatch.entity.KNDB4010Entity;
import com.liu.knbatch.service.SimpleEmailService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.batch.core.JobExecution;
import org.springframework.batch.core.scope.context.ChunkContext;
import org.springframework.batch.repeat.RepeatStatus;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * KNDB4010Tasklet 年末年初停课规则测试
 */
class KNDB4010TaskletTest {

    // 基准日期（星期日）, 跨年那一周打勾, 新年第二周打勾, 是否排课
    @ParameterizedTest(name = "基准日期{0} 跨年周={1} 第二周={2} → 排课={3}")
    @DisplayName("两个勾选框各自只管自己的周")
    @CsvSource({
            "20261220, false, false, true",   // 平时的周（12/21～12/27）
            "20261227, false, false, false",  // 跨年那一周（12/28～1/3）
            "20261227, false, true,  false",
            "20261227, true,  false, true",
            "20270103, false, false, false",  // 新年第二周（1/4～1/10）
            "20270103, true,  false, false",
            "20270103, false, true,  true",
            "20270110, false, false, true",   // 恢复排课（1/11～1/17）
            "20281224, false, true,  false",  // 元旦是星期一：跨年那一周有两周
            "20281231, false, true,  false",
            "20281231, true,  false, true",
            "20290107, true,  false, false"
    })
    void yearEndHoliday(String baseDate, boolean newYearWeek, boolean secondWeek, boolean scheduled) throws Exception {
        KNDB4010Dao dao = mock(KNDB4010Dao.class);
        BatchMailConfigDao mailDao = mock(BatchMailConfigDao.class);
        BatchJobConfigDao configDao = mock(BatchJobConfigDao.class);
        SimpleEmailService emailService = mock(SimpleEmailService.class);

        BatchJobInfo config = new BatchJobInfo();
        config.setNewYearWeekSchedule(newYearWeek);
        config.setSecondWeekSchedule(secondWeek);
        when(configDao.findByJobId("KNDB4010")).thenReturn(config);

        KNDB4010Entity week = new KNDB4010Entity();
        week.setFixedStatus(0);
        week.setStartWeekDate("开始日");
        week.setEndWeekDate("结束日");
        when(dao.getFixedStatusInfo(anyString())).thenReturn(week);

        BatchMailInfo mailInfo = mock(BatchMailInfo.class);
        when(mailInfo.getMailToDevloper()).thenReturn("developer");
        when(mailInfo.getEmailToUser()).thenReturn("teacher");
        when(mailInfo.getMailContentForUser()).thenReturn("FROMDATE～TODATE 的周课程表已自动生成");
        when(mailDao.selectMailInfo("KNDB4010")).thenReturn(mailInfo);

        KNDB4010Tasklet tasklet = new KNDB4010Tasklet();
        ReflectionTestUtils.setField(tasklet, "kndb4010Dao", dao);
        ReflectionTestUtils.setField(tasklet, "mailDao", mailDao);
        ReflectionTestUtils.setField(tasklet, "batchJobConfigDao", configDao);
        ReflectionTestUtils.setField(tasklet, "emailService", emailService);

        Map<String, Object> params = new HashMap<>();
        params.put("baseDate", baseDate);
        params.put("jobMode", "MANUAL");
        ChunkContext context = mock(ChunkContext.class, RETURNS_DEEP_STUBS);
        when(context.getStepContext().getJobParameters()).thenReturn(params);
        JobExecution jobExecution = new JobExecution(1L);
        when(context.getStepContext().getStepExecution().getJobExecution()).thenReturn(jobExecution);

        assertEquals(RepeatStatus.FINISHED, tasklet.execute(null, context));

        if (scheduled) {
            verify(dao).doLsnWeeklySchedual("开始日", "结束日", "kn-lsn-");
            verify(dao).updateWeeklyBatchStatus("开始日", "结束日");
            assertFalse(jobExecution.getExecutionContext().containsKey("warningMessage"));
            verify(emailService).sendBatchNotification(any(), anyString(), anyString(), anyString(), eq(true),
                    eq("开始日～结束日 的周课程表已自动生成"), isNull(), isNull());
        } else {
            verifyNoInteractions(dao); // 停课时连周次表也不查
            String weekName = baseDate.equals("20270103") || baseDate.equals("20290107") ? "新年第二周" : "跨年那一周";
            String warning = jobExecution.getExecutionContext().getString("warningMessage");
            assertEquals("KNDB4010 没有排课（原因：该周停课）",
                    jobExecution.getExecutionContext().getString("warningTitle"));
            assertTrue(warning.contains("勾选「" + weekName + "排课」"), warning);
            // 维护者和老师的两封邮件，内容都只有这一句
            verify(emailService, times(2)).sendBatchNotification(any(), anyString(), anyString(), anyString(), eq(true),
                    matches("^\\d{4}-\\d{2}-\\d{2}～\\d{4}-\\d{2}-\\d{2} 是年末年初停课期间，本次没有自动排课。需要上课的学生，请手动排课。$"), isNull(),
                    eq("停课（年末年初不排课）"));
        }
    }
}
