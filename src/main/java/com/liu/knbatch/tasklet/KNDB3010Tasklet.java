package com.liu.knbatch.tasklet;

import com.liu.knbatch.config.BatchMailInfo;
import com.liu.knbatch.dao.BatchMailConfigDao;
import com.liu.knbatch.dao.KNDB3010Dao;
import com.liu.knbatch.service.SimpleEmailService;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.ResolverStyle;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.batch.core.StepContribution;
import org.springframework.batch.core.scope.context.ChunkContext;
import org.springframework.batch.core.step.tasklet.Tasklet;
import org.springframework.batch.repeat.RepeatStatus;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * KNDB3010 子科目价格年度结转 业务处理任务
 * 概要：每年1月1日把前一年的子科目标准价格复制为新一年的价格，省去老师每年重新录入。
 *       复制后，老师只需在子科目画面修改需要调价的子科目。
 * 业务逻辑：
 * 1. 新年度 = 基准日 baseDate 的年份；来源年度 = 新年度 − 1
 *    baseDate 只接受 4 位年份或 8 位合法日期，其他格式作业失败（parseNewYear）
 *    （不用 MySQL 的 CURDATE()：MySQL 是 UTC，新加坡时间 1/1 00:30 时它还是旧一年）
 * 2. 来源年度没有记录时，不复制，作业正常结束；同时发出警告「来源年度没有记录，未生成新年度」：
 *    手动执行时显示在批处理画面的执行结果里（经由 JobExecution 的 ExecutionContext 交给画面），
 *    邮件的标题和正文开头也标出该警告
 * 3. 把来源年度的全部记录（不看 del_flg）复制为新年度，新年度已存在的跳过
 *
 * @author Liu
 * @version 1.0.0
 */
@Component
public class KNDB3010Tasklet implements Tasklet {

    private static final Logger logger = LoggerFactory.getLogger(KNDB3010Tasklet.class);
    private String jobId = "KNDB3010";
    // 作业执行结果里的警告信息（手动执行画面读取后显示）
    public static final String WARNING_KEY = "warningMessage";

    @Autowired
    private KNDB3010Dao kndb3010Dao;
    @Autowired
    private BatchMailConfigDao mailDao;

    @Autowired(required = false)
    private SimpleEmailService emailService;

    @Override
    public RepeatStatus execute(StepContribution contribution, ChunkContext chunkContext) throws Exception {
        long startTime = System.currentTimeMillis();
        String batchName = "KNDB3010";
        String description = "子科目价格年度结转";
        boolean success = false;
        int srcCount = 0;
        int insertedCount = 0;
        int skippedCount = 0;
        String warning = null; // 来源年度没有记录时的警告
        StringBuilder logContent = new StringBuilder();

        addLog(logContent, "========== " + batchName + " 批处理开始执行 ==========");
        logger.info("========== {} 批处理开始执行 ==========", batchName);

        try {
            // 获取作业参数
            String baseDate = (String) chunkContext.getStepContext()
                    .getJobParameters().get("baseDate");
            String jobMode = (String) chunkContext.getStepContext()
                    .getJobParameters().get("jobMode");

            int newYear = parseNewYear(baseDate);
            int srcYear = newYear - 1;

            addLog(logContent, "批处理参数 - 基准日期: " + baseDate + ", 执行模式: " + jobMode
                    + ", 来源年度: " + srcYear + ", 新年度: " + newYear);
            logger.info("批处理参数 - 基准日期: {}, 执行模式: {}, 来源年度: {}, 新年度: {}",
                    baseDate, jobMode, srcYear, newYear);

            // 步骤1: 来源年度的件数
            srcCount = kndb3010Dao.countByYear(srcYear);
            addLog(logContent, "步骤1: 来源年度 " + srcYear + " 年的子科目记录 : " + srcCount + " 条");
            logger.info("步骤1: 来源年度 {} 年的子科目记录 : {} 条", srcYear, srcCount);

            if (srcCount == 0) {
                // 不复制，正常结束；把警告交给画面（手动执行时显示）和邮件
                warning = srcYear + "年没有子科目记录，未生成" + newYear + "年的价格";
                addLog(logContent, srcYear + " 年没有子科目记录，不复制");
                logger.warn("{} 年没有子科目记录，不复制", srcYear);
                chunkContext.getStepContext().getStepExecution().getJobExecution()
                        .getExecutionContext().putString(WARNING_KEY, warning);
            } else {
                // 步骤2: 复制为新年度（新年度已存在的跳过）
                insertedCount = kndb3010Dao.copyToNewYear(srcYear, newYear);
                skippedCount = srcCount - insertedCount;
                addLog(logContent, "步骤2: 复制到 " + newYear + " 年 : " + insertedCount
                        + " 条，跳过（已存在） : " + skippedCount + " 条");
                logger.info("步骤2: 复制到 {} 年 : {} 条，跳过（已存在） : {} 条",
                        newYear, insertedCount, skippedCount);
            }

            success = true;
            logExecutionResult(batchName, "SUCCESS", srcCount, insertedCount, skippedCount, startTime, logContent);

            return RepeatStatus.FINISHED;

        } catch (Exception e) {
            addLog(logContent, "========== " + batchName + " 批处理执行异常 ==========");
            addLog(logContent, "错误信息: " + e.getMessage());
            logger.error("========== {} 批处理执行异常 ==========", batchName, e);

            success = false;
            logExecutionResult(batchName, "ERROR", srcCount, insertedCount, skippedCount, startTime, logContent);
            throw e;
        } finally {
            // 发送邮件通知（成功、失败都发）
            sendEmailNotification(batchName, description, success, logContent.toString(), warning);
        }
    }

    /**
     * 从基准日期取新年度。只接受 4 位年份（yyyy，手动执行画面输入）
     * 或 8 位合法日期（yyyyMMdd，留空时的今天、自动执行、命令行执行），其他一律格式错误
     */
    private int parseNewYear(String baseDate) {
        if (baseDate != null && baseDate.matches("\\d{4}")) {
            return Integer.parseInt(baseDate);
        }
        try {
            return LocalDate.parse(baseDate,
                    DateTimeFormatter.ofPattern("uuuuMMdd").withResolverStyle(ResolverStyle.STRICT)).getYear();
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("基准日期格式不正确（" + baseDate
                    + "），请输入 4 位年份（如 2027）或 8 位日期（如 20270101）");
        }
    }

    /**
     * 添加日志条目（带时间戳）
     */
    private void addLog(StringBuilder logContent, String message) {
        String timestamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
        logContent.append(String.format("[%s] %s\n", timestamp, message));
    }

    /**
     * 记录执行结果日志
     */
    private void logExecutionResult(String batchName, String status, int srcCount, int insertedCount,
            int skippedCount, long startTime, StringBuilder logContent) {
        long endTime = System.currentTimeMillis();
        long executionTime = endTime - startTime;

        addLog(logContent, "========== " + batchName + " 批处理执行完成 ==========");
        addLog(logContent, "批处理名称: " + batchName);
        addLog(logContent, "执行状态: " + status);
        addLog(logContent, "来源记录数: " + srcCount);
        addLog(logContent, "复制记录数: " + insertedCount);
        addLog(logContent, "跳过记录数: " + skippedCount);
        addLog(logContent, "执行时间: " + executionTime + " ms (" + (executionTime / 1000.0) + " 秒)");
        addLog(logContent, "执行结束时间: " + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")));
        addLog(logContent, "================================================");

        logger.info("========== {} 批处理执行完成 ==========", batchName);
        logger.info("批处理名称: {}", batchName);
        logger.info("执行状态: {}", status);
        logger.info("来源记录数: {}", srcCount);
        logger.info("复制记录数: {}", insertedCount);
        logger.info("跳过记录数: {}", skippedCount);
        logger.info("执行时间: {} ms ({} 秒)", executionTime, executionTime / 1000.0);
        logger.info("================================================");
    }

    /**
     * 发送邮件通知（只发给程序维护者）
     */
    private void sendEmailNotification(String jobName, String description, boolean success, String logContent,
            String warning) {

        try {
            // 从数据库邮件管理表提取邮件管理信息
            BatchMailInfo mailInfo = mailDao.selectMailInfo(jobId);

            if (emailService != null) {
                emailService.setFromEmail(mailInfo.getEmailFrom());
                emailService.setToEmails(mailInfo.getMailToDevloper());
                emailService.sendBatchNotification(jobName, description, success, logContent, warning);

                logger.info("邮件通知发送完成 - jobName: {}, success: {}", jobName, success);
            } else {
                logger.info("邮件服务未启用，跳过邮件发送 - jobName: {}", jobName);
            }
        } catch (Exception e) {
            logger.error("发送邮件通知时出错 - jobName: {}, error: {}", jobName, e.getMessage(), e);
            // 不要因为邮件发送失败而影响批处理任务的状态
        }
    }
}
