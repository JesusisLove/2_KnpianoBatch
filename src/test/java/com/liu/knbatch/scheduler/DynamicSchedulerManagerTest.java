package com.liu.knbatch.scheduler;

import com.liu.knbatch.config.BatchJobInfo;
import com.liu.knbatch.dao.BatchJobConfigDao;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.batch.core.Job;
import org.springframework.batch.core.JobExecution;
import org.springframework.batch.core.launch.JobLauncher;
import org.springframework.context.ApplicationContext;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * 启用状态对定时执行的影响：用真实的定时器每秒执行一次，启动以后再切换开关（不重启）
 */
class DynamicSchedulerManagerTest {

    private volatile boolean enabledInDb; // 数据库里现在的启用状态
    private final AtomicInteger runCount = new AtomicInteger();
    private ThreadPoolTaskScheduler scheduler;
    private ScheduledTaskRegistrar registrar;

    @BeforeEach
    void setUp() {
        scheduler = new ThreadPoolTaskScheduler();
        scheduler.initialize();
    }

    @AfterEach
    void tearDown() {
        registrar.destroy();
        scheduler.shutdown();
    }

    @Test
    @DisplayName("启动后停用：到点不再执行")
    void disabledAfterStartup() throws Exception {
        start(true);
        Thread.sleep(2200);
        assertTrue(runCount.get() > 0, "启用时应该执行");

        enabledInDb = false;
        Thread.sleep(300); // 等正在执行的那一次结束
        int before = runCount.get();
        Thread.sleep(2200);
        assertEquals(before, runCount.get(), "停用以后不应该再执行");
    }

    @Test
    @DisplayName("启动时是停用，之后启用：到点执行")
    void enabledAfterStartup() throws Exception {
        start(false);
        Thread.sleep(2200);
        assertEquals(0, runCount.get(), "停用时不应该执行");

        enabledInDb = true;
        Thread.sleep(2200);
        assertTrue(runCount.get() > 0, "启用以后应该执行");
    }

    private void start(boolean enabled) throws Exception {
        enabledInDb = enabled;

        BatchJobConfigDao dao = mock(BatchJobConfigDao.class);
        when(dao.loadBatchJobs()).thenAnswer(i -> List.of(jobFromDb()));
        when(dao.findByJobId("KNDB9999")).thenAnswer(i -> jobFromDb());

        ApplicationContext context = mock(ApplicationContext.class);
        when(context.getBean("testJob", Job.class)).thenReturn(mock(Job.class));
        JobLauncher launcher = mock(JobLauncher.class);
        when(launcher.run(any(), any())).thenAnswer(i -> {
            runCount.incrementAndGet();
            return new JobExecution(1L);
        });

        DynamicSchedulerManager manager = new DynamicSchedulerManager();
        ReflectionTestUtils.setField(manager, "batchJobConfigDao", dao);
        ReflectionTestUtils.setField(manager, "jobLauncher", launcher);
        ReflectionTestUtils.setField(manager, "applicationContext", context);

        registrar = new ScheduledTaskRegistrar();
        registrar.setTaskScheduler(scheduler);
        manager.configureTasks(registrar);
        registrar.afterPropertiesSet();
    }

    // 每次都新建，和从数据库重新读取一样
    private BatchJobInfo jobFromDb() {
        BatchJobInfo job = new BatchJobInfo();
        job.setJobId("KNDB9999");
        job.setBeanName("testJob");
        job.setCronExpression("* * * * * ?");
        job.setEnabled(enabledInDb);
        return job;
    }
}
