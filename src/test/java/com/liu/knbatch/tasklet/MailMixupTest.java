package com.liu.knbatch.tasklet;

import com.liu.knbatch.config.BatchJobInfo;
import com.liu.knbatch.config.BatchMailInfo;
import com.liu.knbatch.config.DeployEnvironment;
import com.liu.knbatch.dao.BatchJobConfigDao;
import com.liu.knbatch.dao.BatchMailConfigDao;
import com.liu.knbatch.dao.KNDB1010Dao;
import com.liu.knbatch.dao.KNDB2040Dao;
import com.liu.knbatch.dao.KNDB4010Dao;
import com.liu.knbatch.dao.KNDB4020Dao;
import com.liu.knbatch.entity.KNDB1010Entity;
import com.liu.knbatch.entity.KNDB2040Entity;
import com.liu.knbatch.entity.KNDB4010Entity;
import com.liu.knbatch.entity.KNDB4020Entity;
import com.liu.knbatch.service.SimpleEmailService;
import com.liu.knbatch.util.CollisionReportBuilder;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.batch.core.JobExecution;
import org.springframework.batch.core.scope.context.ChunkContext;
import org.springframework.batch.core.step.tasklet.Tasklet;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.util.ReflectionTestUtils;

import java.lang.reflect.Method;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * 邮件串台测试：作业同时执行，或者先后执行时，每封邮件的收件人和内容都必须是这个作业、这一次执行自己的。
 * 不会真的发出邮件，发送的内容都收集在 sent 里检查。
 */
class MailMixupTest {

    /** 所有会发邮件的作业。以后追加会发邮件的作业时，要加到这里 */
    private static final List<Tasklet> ALL_MAIL_TASKLETS = List.of(
            new KNDB1010Tasklet(), new KNDB2020Tasklet(), new KNDB2030Tasklet(), new KNDB2040Tasklet(),
            new KNDB2060Tasklet(), new KNDB3010Tasklet(), new KNDB3020Tasklet(), new KNDB4000Tasklet(), new KNDB4010Tasklet(),
            new KNDB4020Tasklet(), new KNDB4030Tasklet(), new KNDB5000Tasklet());

    private final List<SimpleMailMessage> sent = Collections.synchronizedList(new ArrayList<>());
    private final BatchMailConfigDao mailDao = mock(BatchMailConfigDao.class, withSettings().stubOnly());
    private SimpleEmailService emailService;

    /** 不为空时，两次执行都走到「读取邮件设置」这一步后，才一起继续往下走 */
    private volatile CyclicBarrier meetBeforeMail;

    @BeforeEach
    void setUp() {
        JavaMailSender mailSender = mock(JavaMailSender.class, withSettings().stubOnly());
        doAnswer(call -> {
            sent.add(call.getArgument(0));
            Thread.sleep(1); // 发送邮件需要一点时间
            return null;
        }).when(mailSender).send(any(SimpleMailMessage.class));

        emailService = new SimpleEmailService();
        ReflectionTestUtils.setField(emailService, "mailSender", mailSender);
        ReflectionTestUtils.setField(emailService, "sendOnSuccess", true);
        ReflectionTestUtils.setField(emailService, "sendOnFailure", true);
        ReflectionTestUtils.setField(emailService, "deployEnvironment", new DeployEnvironment("production"));

        when(mailDao.selectMailInfo(anyString())).thenAnswer(call -> {
            if (meetBeforeMail != null) {
                meetBeforeMail.await(10, TimeUnit.SECONDS);
            }
            String jobId = call.getArgument(0);
            BatchMailInfo info = new BatchMailInfo();
            info.setEmailFrom("from@example.com");
            info.setMailToDevloper(jobId + "-developer@example.com");
            info.setEmailToUser(jobId + "-teacher@example.com");
            info.setMailContentForUser("FROMDATE～TODATE");
            return info;
        });
    }

    @Test
    @DisplayName("12个作业同时发邮件，每封邮件都发给自己的收件人")
    void differentJobsAtTheSameTime() throws Exception {
        int count = ALL_MAIL_TASKLETS.size();
        ExecutorService pool = Executors.newFixedThreadPool(count);
        Map<String, Integer> wrong = new TreeMap<>();
        for (int round = 0; round < 200; round++) {
            sent.clear();
            CyclicBarrier start = new CyclicBarrier(count);
            List<Callable<Void>> jobs = new ArrayList<>();
            for (Tasklet tasklet : ALL_MAIL_TASKLETS) {
                inject(tasklet);
                jobs.add(() -> {
                    start.await(10, TimeUnit.SECONDS);
                    sendMail(tasklet);
                    return null;
                });
            }
            for (Future<Void> result : pool.invokeAll(jobs)) {
                result.get();
            }
            for (SimpleMailMessage mail : sent) {
                String jobId = mail.getSubject().replaceAll(".*(KNDB\\d{4}).*", "$1");
                if (!mail.getTo()[0].startsWith(jobId)) {
                    wrong.merge(jobId, 1, Integer::sum);
                }
            }
            // KNDB3010 和 KNDB5000 只发给维护者；KNDB3020 没有更新档案时也只发给维护者；其他 9 个作业发给维护者和老师
            assertEquals(21, sent.size());
        }
        pool.shutdown();
        assertEquals(Map.of(), wrong, "发错收件人的邮件件数");
    }

    @Test
    @DisplayName("KNDB1010 同时执行两次，邮件里各写各的学生")
    void kndb1010Twice() throws Exception {
        Tasklet tasklet = kndb1010(new AtomicBoolean(false));
        runTogether(tasklet, today(), today());
        assertEquals(Set.of("学生0000-01", "学生0000-02"), studentsInTeacherMails());
    }

    @Test
    @DisplayName("KNDB1010 这次执行失败时，邮件里不出现上次执行的学生")
    void kndb1010FailsAfterSuccess() throws Exception {
        AtomicBoolean fail = new AtomicBoolean(false);
        Tasklet tasklet = kndb1010(fail);
        tasklet.execute(mock(org.springframework.batch.core.StepContribution.class), context(today()));
        sent.clear();
        fail.set(true);
        assertThrows(IllegalStateException.class, () -> tasklet.execute(null, context(today())));
        assertEquals(Set.of(), studentsInTeacherMails());
    }

    @Test
    @DisplayName("KNDB2040 执行失败时，维护者收到执行日志，用户收到看得懂的说明")
    void kndb2040Fails() throws Exception {
        Tasklet tasklet = inject(new KNDB2040Tasklet());
        KNDB2040Dao dao = kndb2040Dao();
        when(dao.getRegisteredDocument(any(), any(), any(), any())).thenReturn(new KNDB2040Entity());
        ReflectionTestUtils.setField(tasklet, "kndb2040Dao", dao);
        ChunkContext context = mock(ChunkContext.class, RETURNS_DEEP_STUBS);
        when(context.getStepContext().getJobParameters()).thenReturn(KNDB2040_PARAMS);

        assertThrows(IllegalStateException.class, () -> tasklet.execute(null, context));

        assertEquals(2, sent.size());
        assertEquals("KNDB2040-developer@example.com", sent.get(0).getTo()[0]);
        assertTrue(sent.get(0).getText().contains("错误信息: 这次升级的档案已经登记过"));
        assertEquals("[KNBatch] KNDB2040 执行失败", sent.get(1).getSubject());
        assertEquals(List.of("老师您好：\n\n"
                + "您刚才执行的「学生指定月课费金额修正」没有成功，课程级别、课费和学生档案都没有改动。\n\n"
                + "学生：学生0000\n科目：Piano\n升级后的级别：Grade4-Grade5\n起价年月：2026 年 3 月\n\n"
                + "系统已经给维护人员发送了邮件，请他们处理这个问题。\n"
                + "请您稍后再执行一次。如果还是失败，请等维护人员处理好以后再执行。"), teacherMails());
    }

    @Test
    @DisplayName("KNDB4010 同时执行两次，邮件里各写各的周")
    void kndb4010Twice() throws Exception {
        runTogether(kndb4010(0), "20260906", "20260913");
        assertEquals(Set.of("20260907～周末20260907", "20260914～周末20260914"), Set.copyOf(teacherMails()));
    }

    @Test
    @DisplayName("KNDB4010 这一周已经排过课时，邮件里写的是这一周，不是上次执行的周")
    void kndb4010AlreadyScheduled() throws Exception {
        Tasklet tasklet = kndb4010(0);
        tasklet.execute(null, context("20260906"));
        sent.clear();
        ReflectionTestUtils.setField(tasklet, "kndb4010Dao", kndb4010Dao(1));
        tasklet.execute(null, context("20260913"));
        assertEquals(List.of("20260914～周末20260914"), teacherMails());
    }

    @Test
    @DisplayName("KNDB4020 同时执行两次，邮件里各写各的周")
    void kndb4020Twice() throws Exception {
        KNDB4020Dao dao = mock(KNDB4020Dao.class, withSettings().stubOnly());
        when(dao.getWeekRange(anyString())).thenAnswer(call -> {
            String date = call.getArgument(0, String.class).replace("-", "");
            return Map.of("startDate", date, "endDate", "周末" + date);
        });
        when(dao.countExistingLessons(anyString(), anyString())).thenReturn(1);
        when(dao.getAutoLessons(anyString(), anyString())).thenReturn(List.of(lesson(10, 0)));
        when(dao.getExistingLessons(anyString(), anyString())).thenReturn(List.of(lesson(10, 15)));
        CollisionReportBuilder report = mock(CollisionReportBuilder.class, withSettings().stubOnly());
        when(report.buildReport(anyList(), anyString(), anyString())).thenReturn("");

        Tasklet tasklet = inject(new KNDB4020Tasklet());
        ReflectionTestUtils.setField(tasklet, "kndb4020Dao", dao);
        ReflectionTestUtils.setField(tasklet, "reportBuilder", report);
        runTogether(tasklet, "20260906", "20260913");
        assertEquals(Set.of("20260907～周末20260907", "20260914～周末20260914"), Set.copyOf(teacherMails()));
    }

    // ---------- 以下是准备数据用的方法 ----------

    private Tasklet inject(Tasklet tasklet) {
        ReflectionTestUtils.setField(tasklet, "mailDao", mailDao);
        ReflectionTestUtils.setField(tasklet, "emailService", emailService);
        if (tasklet instanceof KNDB2040Tasklet) {
            ReflectionTestUtils.setField(tasklet, "kndb2040Dao", kndb2040Dao());
        }
        return tasklet;
    }

    private static final Map<String, Object> KNDB2040_PARAMS = Map.of("stuId", "stu", "subjectId", "sub",
            "newSubjectSubId", "sub-eda", "newLessonFee", 80.0, "newLessonFeeAdjusted", 0.0,
            "startYearMonth", "2026-03", "forceExecute", "false");

    private KNDB2040Dao kndb2040Dao() {
        KNDB2040Dao dao = mock(KNDB2040Dao.class, withSettings().stubOnly());
        when(dao.getNamesForMail("stu", "sub", "sub-eda", 2026)).thenReturn(
                Map.of("stuName", "学生0000", "subjectName", "Piano", "subjectSubName", "Grade4-Grade5"));
        return dao;
    }

    /** 只执行作业里发邮件的部分。文字参数传作业编号，成功与否传 true，其他传 null */
    private void sendMail(Tasklet tasklet) throws Exception {
        Method method = Arrays.stream(tasklet.getClass().getDeclaredMethods())
                .filter(m -> m.getName().equals("sendEmailNotification")).findFirst().orElseThrow();
        method.setAccessible(true);
        String jobId = tasklet.getClass().getSimpleName().substring(0, 8);
        Object[] args = Arrays.stream(method.getParameterTypes())
                .map(type -> type == String.class ? jobId : type == boolean.class ? (Object) true
                        : type == int.class ? (Object) 0
                        : type == List.class ? (Object) List.of()
                        : type == Map.class ? (Object) KNDB2040_PARAMS : null)
                .toArray();
        method.invoke(tasklet, args);
    }

    private void runTogether(Tasklet tasklet, String baseDate1, String baseDate2) throws Exception {
        meetBeforeMail = new CyclicBarrier(2);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        List<Callable<Object>> runs = new ArrayList<>();
        for (String baseDate : List.of(baseDate1, baseDate2)) {
            ChunkContext context = context(baseDate);
            runs.add(() -> tasklet.execute(mock(org.springframework.batch.core.StepContribution.class), context));
        }
        for (Future<Object> result : pool.invokeAll(runs)) {
            result.get();
        }
        pool.shutdown();
    }

    private ChunkContext context(String baseDate) {
        ChunkContext context = mock(ChunkContext.class, RETURNS_DEEP_STUBS);
        when(context.getStepContext().getJobParameters()).thenReturn(Map.of("baseDate", baseDate, "jobMode", "MANUAL"));
        JobExecution jobExecution = new JobExecution(1L);
        when(context.getStepContext().getStepExecution().getJobExecution()).thenReturn(jobExecution);
        return context;
    }

    /** KNDB1010 只处理当前月，所以基准日期用今天 */
    private String today() {
        return LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE);
    }

    /** 每次执行查到一个级别错误的学生，名字是「学生0000-第几次执行」；改完以后再查是 0 件。fail 为 true 时查询出错 */
    private Tasklet kndb1010(AtomicBoolean fail) {
        AtomicInteger runs = new AtomicInteger();
        ThreadLocal<Boolean> fixed = ThreadLocal.withInitial(() -> false);
        KNDB1010Dao dao = mock(KNDB1010Dao.class, withSettings().stubOnly());
        when(dao.getLessonListToFix(anyString())).thenAnswer(call -> {
            if (fail.get()) {
                throw new IllegalStateException("数据库连接不上");
            }
            if (fixed.get()) {
                return List.of();
            }
            fixed.set(true);
            KNDB1010Entity lesson = new KNDB1010Entity();
            lesson.setStuName(String.format("学生0000-%02d", runs.incrementAndGet()));
            return List.of(lesson);
        });
        Tasklet tasklet = inject(new KNDB1010Tasklet());
        ReflectionTestUtils.setField(tasklet, "kndb1010Dao", dao);
        return tasklet;
    }

    private Tasklet kndb4010(int fixedStatus) {
        BatchJobConfigDao configDao = mock(BatchJobConfigDao.class, withSettings().stubOnly());
        when(configDao.findByJobId("KNDB4010")).thenReturn(new BatchJobInfo());
        Tasklet tasklet = inject(new KNDB4010Tasklet());
        ReflectionTestUtils.setField(tasklet, "batchJobConfigDao", configDao);
        ReflectionTestUtils.setField(tasklet, "kndb4010Dao", kndb4010Dao(fixedStatus));
        return tasklet;
    }

    /** @param fixedStatus 0：这一周还没有排课，1：已经排过课 */
    private KNDB4010Dao kndb4010Dao(int fixedStatus) {
        KNDB4010Dao dao = mock(KNDB4010Dao.class, withSettings().stubOnly());
        when(dao.getFixedStatusInfo(anyString())).thenAnswer(call -> {
            String date = call.getArgument(0, String.class).replace("-", "");
            KNDB4010Entity week = new KNDB4010Entity();
            week.setFixedStatus(fixedStatus);
            week.setStartWeekDate(date);
            week.setEndWeekDate("周末" + date);
            return week;
        });
        return dao;
    }

    private KNDB4020Entity lesson(int hour, int minute) {
        KNDB4020Entity lesson = new KNDB4020Entity();
        lesson.setSchedualDateTime(LocalDateTime.of(2026, 9, 7, hour, minute));
        lesson.setClassDuration(60);
        lesson.setSubjectId("钢琴");
        return lesson;
    }

    /** 发给老师的邮件里，「执行日志」部分的内容 */
    private List<String> teacherMails() {
        return sent.stream().filter(mail -> mail.getTo()[0].contains("-teacher@"))
                .map(mail -> mail.getText().split("★-+\n")[1].trim()).collect(Collectors.toList());
    }

    private Set<String> studentsInTeacherMails() {
        Set<String> students = new TreeSet<>();
        for (String mail : teacherMails()) {
            java.util.regex.Matcher matcher = java.util.regex.Pattern.compile("学生\\d{4}-\\d{2}").matcher(mail);
            while (matcher.find()) {
                students.add(matcher.group());
            }
        }
        return students;
    }
}
