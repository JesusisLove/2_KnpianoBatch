package com.liu.knbatch.scheduler;

import com.liu.knbatch.config.BatchJobInfo;
import com.liu.knbatch.dao.BatchJobConfigDao;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.batch.core.Job;
import org.springframework.batch.core.JobExecution;
import org.springframework.batch.core.JobParameters;
import org.springframework.batch.core.JobParametersBuilder;
import org.springframework.batch.core.launch.JobLauncher;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.scheduling.annotation.SchedulingConfigurer;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;
import org.springframework.scheduling.support.CronTrigger;
import org.springframework.stereotype.Component;

import javax.annotation.PostConstruct;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * 动态定时任务管理器
 * 基于XML配置自动注册和管理所有定时任务
 * 实现完全动态的定时任务系统
 * 
 * @author liu
 * @version 1.0.0
 */
@Component
public class DynamicSchedulerManager implements SchedulingConfigurer {
    
    private static final Logger logger = LoggerFactory.getLogger(DynamicSchedulerManager.class);
    private static final DateTimeFormatter DATE_FORMATTER = DateTimeFormatter.ofPattern("yyyyMMdd");
    
    @Autowired
    private BatchJobConfigDao batchJobConfigDao;
    
    @Autowired
    private JobLauncher jobLauncher;
    
    @Autowired
    private ApplicationContext applicationContext;
    
    @PostConstruct
    public void init() {
        logger.info("========================================");
        logger.info("动态定时任务管理器初始化完成");
        logger.info("基于XML配置自动注册定时任务");
        logger.info("系统启动时间: {}", java.time.LocalDateTime.now().format(
                java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")));
        logger.info("系统时区: {}", java.time.ZoneId.systemDefault());
        logger.info("========================================");
    }
    
    @Override
    public void configureTasks(ScheduledTaskRegistrar taskRegistrar) {
        // 停用的作业也要注册，这样以后在画面上启用时，不用重启就能执行。到点时执行不执行，由 executeBatchJob 判断
        List<BatchJobInfo> allJobs = batchJobConfigDao.loadBatchJobs();
        
        logger.info("开始注册动态定时任务...");
        
        for (BatchJobInfo jobInfo : allJobs) {
            if (jobInfo.getCronExpression() != null && !jobInfo.getCronExpression().trim().isEmpty()) {
                registerScheduledTask(taskRegistrar, jobInfo);
            }
        }
        
        logger.info("动态定时任务注册完成");
        logger.info("========================================");
    }
    
    /**
     * 注册单个定时任务
     */
    private void registerScheduledTask(ScheduledTaskRegistrar taskRegistrar, BatchJobInfo jobInfo) {
        try {
            CronTrigger cronTrigger = new CronTrigger(jobInfo.getCronExpression());
            
            // 创建定时任务
            Runnable task = () -> executeBatchJob(jobInfo);
            
            // 注册定时任务
            taskRegistrar.addTriggerTask(task, cronTrigger);
            
            // 使用XML配置中的描述，而不是硬编码
            String cronDesc = jobInfo.getCronDescription() != null ? 
                              jobInfo.getCronDescription() : jobInfo.getCronExpression();
            
            logger.info("已注册定时任务: {} - {} ({})", 
                    jobInfo.getJobId(), jobInfo.getDescription(), cronDesc);
            
        } catch (Exception e) {
            logger.error("注册定时任务失败: {} - {}", jobInfo.getJobId(), e.getMessage(), e);
        }
    }
    
    /**
     * 执行批处理作业
     */
    private void executeBatchJob(BatchJobInfo jobInfo) {
        String jobId = jobInfo.getJobId();
        String description = jobInfo.getDescription();
        
        try {
            // 到点时从数据库读取现在的启用状态，画面上的开关不用重启就能生效
            BatchJobInfo current = batchJobConfigDao.findByJobId(jobId);
            if (current == null || !current.isEnabled()) {
                logger.info("=== {} 已停用，本次不执行 ===", jobId);
                return;
            }
            
            LocalDate currentDate = LocalDate.now();
            String baseDate = currentDate.format(DATE_FORMATTER);
            
            logger.info("=== {} 定时批处理开始执行 ===", jobId);
            logger.info("业务模块: {}", description);
            logger.info("执行时间: {}", java.time.LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss EEEE")));
            
            // 使用XML配置中的目标描述，消除硬编码
            String targetDescription = jobInfo.getTargetDescription() != null ? 
                                       jobInfo.getTargetDescription() : description;
            logger.info("处理目标: [{}] {}", jobId, targetDescription);
            
            logger.info("基准日期: {}", baseDate);
            
            // 动态获取Job实例
            Job job = applicationContext.getBean(jobInfo.getBeanName(), Job.class);
            
            // 构建作业参数
            JobParameters jobParameters = new JobParametersBuilder()
                    .addString("baseDate", baseDate)
                    .addString("jobMode", "SCHEDULED")
                    .addString("businessModule", jobId)
                    .addLong("timestamp", System.currentTimeMillis())
                    .toJobParameters();
            
            // 执行作业
            JobExecution execution = jobLauncher.run(job, jobParameters);
            
            // 检查执行结果
            String status = execution.getStatus().toString();
            if ("COMPLETED".equals(status)) {
                logger.info("=== {} 定时批处理执行成功 ===", jobId);
            } else {
                logger.error("=== {} 定时批处理执行失败，状态: {} ===", jobId, status);
            }
            
        } catch (Exception e) {
            logger.error("=== {} 定时批处理执行异常 ===", jobId, e);
        }
    }
}