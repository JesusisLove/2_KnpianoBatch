package com.liu.knbatch.config;

import com.liu.knbatch.tasklet.KNDB3010Tasklet;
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
 * KNDB3010 子科目价格年度结转 批处理配置类
 *      每年1月1日把前一年的子科目标准价格复制为新一年的价格，省去老师每年重新录入
 * @author Liu
 * @version 1.0.0
 */
@Configuration
public class KNDB3010Config {
    
    // private static final Logger logger = LoggerFactory.getLogger(KNDB3010Config.class);
    
    @Autowired
    private JobBuilderFactory jobBuilderFactory;
    
    @Autowired
    private StepBuilderFactory stepBuilderFactory;
    
    @Autowired
    private KNDB3010Tasklet kndb3010Tasklet;
    
    /**
     * KNDB3010 批处理作业配置
     * 子科目价格年度结转作业
     */
    @Bean("kndb3010Job")
    public Job kndb3010Job() {
        return jobBuilderFactory.get("KNDB3010")
                .incrementer(new RunIdIncrementer())
                .listener(new KNDB3010JobExecutionListener())
                .start(kndb3010Step())
                .build();
    }
    
    /**
     * KNDB3010 步骤配置
     * 子科目价格年度结转步骤
     */
    @Bean("kndb3010Step")
    public Step kndb3010Step() {
        return stepBuilderFactory.get("KNDB3010_STEP")
                .tasklet(kndb3010Tasklet)
                .build();
    }
    
    /**
     * KNDB3010 作业执行监听器
     * 监控子科目价格年度结转作业的执行状态
     */
    public static class KNDB3010JobExecutionListener extends JobExecutionListenerSupport {
        
        private static final Logger logger = LoggerFactory.getLogger(KNDB3010JobExecutionListener.class);
        
        @Override
        public void beforeJob(JobExecution jobExecution) {
            String jobName = jobExecution.getJobInstance().getJobName();
            String baseDate = jobExecution.getJobParameters().getString("baseDate");
            String jobMode = jobExecution.getJobParameters().getString("jobMode");
            String businessModule = jobExecution.getJobParameters().getString("businessModule");
            
            logger.info("*************************************************");
            logger.info("KNDB3010 子科目价格年度结转作业开始执行");
            logger.info("作业名称: {}", jobName);
            logger.info("业务模块: {}", businessModule);
            logger.info("执行模式: {}", jobMode);
            logger.info("基准日期: {}", baseDate);
            logger.info("作业ID: {}", jobExecution.getId());
            logger.info("开始时间: {}", jobExecution.getStartTime());
            logger.info("业务描述: 把前一年的子科目价格复制为新一年的价格（新一年已存在的跳过）");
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
            logger.info("KNDB3010 子科目价格年度结转作业执行完成");
            logger.info("作业名称: {}", jobName);
            logger.info("业务模块: {}", businessModule);
            logger.info("作业ID: {}", jobExecution.getId());
            logger.info("执行状态: {}", status);
            logger.info("开始时间: {}", jobExecution.getStartTime());
            logger.info("结束时间: {}", jobExecution.getEndTime());
            logger.info("执行耗时: {} ms ({} 秒)", duration, duration / 1000.0);
            
            // 根据执行状态输出不同级别的日志
            if ("COMPLETED".equals(status)) {
                logger.info("✅ 子科目价格年度结转处理成功");
            } else if ("FAILED".equals(status)) {
                logger.error("❌ 子科目价格年度结转处理失败");
            } else {
                logger.warn("⚠️ 子科目价格年度结转处理状态异常: {}", status);
            }
            
            // 如果有异常，记录异常信息
            if (!jobExecution.getAllFailureExceptions().isEmpty()) {
                logger.error("KNDB3010 子科目价格年度结转作业执行异常:");
                for (Throwable throwable : jobExecution.getAllFailureExceptions()) {
                    logger.error("  - {}: {}", throwable.getClass().getSimpleName(), throwable.getMessage());
                }
            }
            
            logger.info("*************************************************");
        }
    }
}