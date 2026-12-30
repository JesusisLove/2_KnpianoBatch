package com.liu.knbatch.config;

import com.liu.knbatch.tasklet.KNDB3020Tasklet;
import org.springframework.batch.core.Job;
import org.springframework.batch.core.Step;
import org.springframework.batch.core.configuration.annotation.JobBuilderFactory;
import org.springframework.batch.core.configuration.annotation.StepBuilderFactory;
import org.springframework.batch.core.launch.support.RunIdIncrementer;
import org.springframework.batch.core.listener.JobExecutionListenerSupport;
import org.springframework.batch.core.JobExecution;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * KNDB3020 年度固定总课时更新 批处理配置类
 *      每年1月1日把前一年度固定总课时小于43节的学生，在学生档案里更新成43节
 * @author Liu
 * @version 1.0.0
 */
@Configuration
public class KNDB3020Config {
    
    // private static final Logger logger = LoggerFactory.getLogger(KNDB3020Config.class);
    
    @Autowired
    private JobBuilderFactory jobBuilderFactory;
    
    @Autowired
    private StepBuilderFactory stepBuilderFactory;
    
    @Autowired
    private KNDB3020Tasklet kndb3020Tasklet;
    
    /**
     * KNDB3020 批处理作业配置
     * 年度固定总课时更新作业
     */
    @Bean("kndb3020Job")
    public Job kndb3020Job() {
        return jobBuilderFactory.get("KNDB3020")
                .incrementer(new RunIdIncrementer())
                .listener(new KNDB3020JobExecutionListener())
                .start(kndb3020Step())
                .build();
    }
    
    /**
     * KNDB3020 步骤配置
     * 年度固定总课时更新步骤
     */
    @Bean("kndb3020Step")
    public Step kndb3020Step() {
        return stepBuilderFactory.get("KNDB3020_STEP")
                .tasklet(kndb3020Tasklet)
                .build();
    }
    
    /**
     * KNDB3020 作业执行监听器
     * 监控年度固定总课时更新作业的执行状态
     */
    public static class KNDB3020JobExecutionListener extends JobExecutionListenerSupport {
        
        private static final Logger logger = LoggerFactory.getLogger(KNDB3020JobExecutionListener.class);
        
        @Override
        public void beforeJob(JobExecution jobExecution) {
            String jobName = jobExecution.getJobInstance().getJobName();
            String baseDate = jobExecution.getJobParameters().getString("baseDate");
            String jobMode = jobExecution.getJobParameters().getString("jobMode");
            String businessModule = jobExecution.getJobParameters().getString("businessModule");
            
            logger.info("*************************************************");
            logger.info("KNDB3020 年度固定总课时更新作业开始执行");
            logger.info("作业名称: {}", jobName);
            logger.info("业务模块: {}", businessModule);
            logger.info("执行模式: {}", jobMode);
            logger.info("基准日期: {}", baseDate);
            logger.info("作业ID: {}", jobExecution.getId());
            logger.info("开始时间: {}", jobExecution.getStartTime());
            logger.info("业务描述: 把前一年度固定总课时小于43节的学生，在学生档案里更新成43节");
            logger.info("*************************************************");
        }
        
        @Override
        public void afterJob(JobExecution jobExecution) {
            String jobName = jobExecution.getJobInstance().getJobName();
            String status = jobExecution.getStatus().toString();
            String businessModule = jobExecution.getJobParameters().getString("businessModule");
            long duration = 0;
            
            if (jobExecution.getStartTime() != null && jobExecution.getEndTime() != null) {
                duration = jobExecution.getEndTime().getTime() - jobExecution.getStartTime().getTime();
            }
            
            logger.info("*************************************************");
            logger.info("KNDB3020 年度固定总课时更新作业执行完成");
            logger.info("作业名称: {}", jobName);
            logger.info("业务模块: {}", businessModule);
            logger.info("作业ID: {}", jobExecution.getId());
            logger.info("执行状态: {}", status);
            logger.info("开始时间: {}", jobExecution.getStartTime());
            logger.info("结束时间: {}", jobExecution.getEndTime());
            logger.info("执行耗时: {} ms ({} 秒)", duration, duration / 1000.0);
            
            // 根据执行状态输出不同级别的日志
            if ("COMPLETED".equals(status)) {
                logger.info("✅ 年度固定总课时更新处理成功");
            } else if ("FAILED".equals(status)) {
                logger.error("❌ 年度固定总课时更新处理失败");
            } else {
                logger.warn("⚠️ 年度固定总课时更新处理状态异常: {}", status);
            }
            
            // 如果有异常，记录异常信息
            if (!jobExecution.getAllFailureExceptions().isEmpty()) {
                logger.error("KNDB3020 年度固定总课时更新作业执行异常:");
                for (Throwable throwable : jobExecution.getAllFailureExceptions()) {
                    logger.error("  - {}: {}", throwable.getClass().getSimpleName(), throwable.getMessage());
                }
            }
            
            logger.info("*************************************************");
        }
    }
}