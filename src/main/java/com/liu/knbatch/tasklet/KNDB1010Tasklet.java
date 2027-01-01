package com.liu.knbatch.tasklet;

import com.liu.knbatch.config.BatchMailInfo;
import com.liu.knbatch.dao.BatchMailConfigDao;
import com.liu.knbatch.dao.KNDB1010Dao;
import com.liu.knbatch.entity.KNDB1010Entity;
import com.liu.knbatch.service.SimpleEmailService;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.batch.core.StepContribution;
import org.springframework.batch.core.scope.context.ChunkContext;
import org.springframework.batch.core.step.tasklet.Tasklet;
import org.springframework.batch.repeat.RepeatStatus;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.text.DecimalFormat;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/**
 * KNDB1010 钢琴课程级别矫正 业务处理任务
 * 
 * 每天检查当前月所有学生的课，课程表的级别和学生档案里最新的级别不一致时改正：
 * 1. 只处理当前月。对照的是「最新的级别」，用在过去的月份会把升级以前的课改错（过去的月份用 KNDB2040）
 * 2. 还没签到（没有课费）的课，只改级别
 * 3. 已经签到（产生了课费）、还没付钱的课，级别和课费一起改。月计划课的课费是 0 时（当月第 5 节），课费保持 0
 * 4. 已经付了钱的课（包括预支付），级别和课费都不改
 * 5. 档案表只用来对照，不更新
 * 更新课程表和课费表在同一事务内执行，中途失败时全部恢复。
 * 有数据被修改时才给老师发邮件；程序维护者在有修改或者执行失败时收到邮件。
 * 
 * @author Liu
 * @version 1.0.0
 */
@Component
public class KNDB1010Tasklet implements Tasklet {
    
    private static final Logger logger = LoggerFactory.getLogger(KNDB1010Tasklet.class);
    private static final DateTimeFormatter DATE_FORMATTER = DateTimeFormatter.ofPattern("yyyyMMdd");
    private static final DateTimeFormatter MONTH_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM");

    /** 课程类型：月计划课 */
    private static final int LESSON_TYPE_MONTHLY_SCHEDUAL = 1;

    private String jobId = "KNDB1010";
    
    @Autowired
    private KNDB1010Dao kndb1010Dao;
    @Autowired
    private BatchMailConfigDao mailDao;

    @Autowired(required = false)
    private SimpleEmailService emailService;

    @Override
    @Transactional
    public RepeatStatus execute(StepContribution contribution, ChunkContext chunkContext) throws Exception {
        long startTime = System.currentTimeMillis();
        String batchName = "KNDB1010";
        String description = "钢琴课程级别矫正";

        // 获取作业参数
        String baseDate = (String) chunkContext.getStepContext()
                .getJobParameters().get("baseDate");
        String jobMode = (String) chunkContext.getStepContext()
                .getJobParameters().get("jobMode");

        // 只处理当前月。在 try 之前抛出，所以不更新数据，也不发邮件
        String targetMonth = LocalDate.parse(baseDate, DATE_FORMATTER).format(MONTH_FORMATTER);
        String currentMonth = LocalDate.now().format(MONTH_FORMATTER);
        if (!targetMonth.equals(currentMonth)) {
            throw new IllegalArgumentException("KNDB1010 只处理当前月（" + currentMonth
                    + "），没有执行。过去的月份请用 KNDB2040 手动执行");
        }

        boolean success = false;
        int updatedCount = 0;
        List<KNDB1010Entity> lessons = new ArrayList<>();
        StringBuilder logContent = new StringBuilder();

        addLog(logContent, "========== " + batchName + " 批处理开始执行 ==========");
        logger.info("========== {} 批处理开始执行 ==========", batchName);

        try {
            addLog(logContent, "批处理参数 - 基准日期: " + baseDate + ", 执行模式: " + jobMode);
            logger.info("批处理参数 - 基准日期: {}, 执行模式: {}", baseDate, jobMode);

            addLog(logContent, "目标处理月份: " + targetMonth);
            logger.info("目标处理月份: {}", targetMonth);

            // 步骤1: 查找修正对象（已经付了钱的课不包括在内）
            lessons = kndb1010Dao.getLessonListToFix(targetMonth);
            addLog(logContent, "步骤1: 级别和档案不一致的课: " + lessons.size() + " 节");
            logger.info("步骤1: 级别和档案不一致的课: {} 节", lessons.size());

            // 步骤2: 更新课程表的级别；已经产生课费的课，课费一起更新
            for (KNDB1010Entity lesson : lessons) {
                kndb1010Dao.updateLessonSubjectSubId(lesson.getLessonId(), lesson.getNewSubjectSubId());
                if (needsFeeUpdate(lesson)) {
                    kndb1010Dao.updateLsnFee(lesson.getLsnFeeId(), lesson.getLessonId(), lesson.getNewLsnFee());
                }
                updatedCount++;

                String detailInfo = "  - 课程ID: " + lesson.getLessonId() + ", 学生ID: " + lesson.getStuId()
                        + ", 排课日期: " + lesson.getSchedualDate()
                        + ", 级别: " + lesson.getSubjectSubName() + " → " + lesson.getNewSubjectSubName()
                        + (needsFeeUpdate(lesson) ? ", 课费: " + feeChange(lesson) : "");
                addLog(logContent, detailInfo);
                logger.info(detailInfo);
            }
            addLog(logContent, "步骤2: 修改完成: " + updatedCount + " 节");
            logger.info("步骤2: 修改完成: {} 节", updatedCount);

            // 验证: 再查一次，应该是 0 件
            String status = "SUCCESS";
            if (updatedCount > 0) {
                int remaining = kndb1010Dao.getLessonListToFix(targetMonth).size();
                if (remaining == 0) {
                    addLog(logContent, "验证: 成功 - 没有剩余的修正对象");
                    logger.info("验证: 成功 - 没有剩余的修正对象");
                } else {
                    status = "WARNING";
                    addLog(logContent, "验证: 警告 - 仍有 " + remaining + " 节课的级别没有改正");
                    logger.warn("验证: 警告 - 仍有 {} 节课的级别没有改正", remaining);
                }
            }

            success = true;
            logExecutionResult(batchName, status, lessons.size(), updatedCount, startTime, logContent);

            // 更新贡献统计
            contribution.incrementReadCount();
            contribution.incrementWriteCount(updatedCount);

            return RepeatStatus.FINISHED;

        } catch (Exception e) {
            addLog(logContent, "========== " + batchName + " 批处理执行异常 ==========");
            addLog(logContent, "错误信息: " + e.getMessage());
            addLog(logContent, "这次的修改已经全部恢复");
            logger.error("========== {} 批处理执行异常 ==========", batchName, e);

            success = false;
            logExecutionResult(batchName, "ERROR", lessons.size(), 0, startTime, logContent);
            throw e;
        } finally {
            // 没有修改、也没有失败时，谁都不发
            if (updatedCount > 0 || !success) {
                sendEmailNotification(batchName, description, success, logContent.toString(), lessons);
            }
        }
    }

    /**
     * 要不要改课费：没有课费的课不改；月计划课的课费是 0 时（当月第 5 节），保持 0
     */
    private boolean needsFeeUpdate(KNDB1010Entity lesson) {
        if (lesson.getLsnFeeId() == null) {
            return false;
        }
        return !(lesson.getLessonType() == LESSON_TYPE_MONTHLY_SCHEDUAL && lesson.getLsnFee() == 0);
    }

    /** 课费的变化，例：75 → 100 */
    private String feeChange(KNDB1010Entity lesson) {
        DecimalFormat format = new DecimalFormat("0.##");
        return format.format(lesson.getLsnFee()) + " → " + format.format(lesson.getNewLsnFee());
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
     * 
     * @param batchName 批处理名称
     * @param status 执行状态
     * @param readCount 读取记录数
     * @param writeCount 写入记录数
     * @param startTime 开始时间
     * @param logContent 日志内容收集器
     */
    private void logExecutionResult(String batchName, String status, int readCount, int writeCount, long startTime, StringBuilder logContent) {
        long endTime = System.currentTimeMillis();
        long executionTime = endTime - startTime;
        
        addLog(logContent, "========== " + batchName + " 批处理执行完成 ==========");
        addLog(logContent, "批处理名称: " + batchName);
        addLog(logContent, "执行状态: " + status);
        addLog(logContent, "发现错误记录数: " + readCount);
        addLog(logContent, "矫正记录数: " + writeCount);
        addLog(logContent, "执行时间: " + executionTime + " ms (" + (executionTime / 1000.0) + " 秒)");
        addLog(logContent, "执行结束时间: " + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")));
        addLog(logContent, "================================================");
        
        logger.info("========== {} 批处理执行完成 ==========", batchName);
        logger.info("批处理名称: {}", batchName);
        logger.info("执行状态: {}", status);
        logger.info("发现错误记录数: {}", readCount);
        logger.info("矫正记录数: {}", writeCount);
        logger.info("执行时间: {} ms ({} 秒)", executionTime, executionTime / 1000.0);
        logger.info("执行结束时间: {}", LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")));
        logger.info("================================================");
    }
    
    /**
     * 发送邮件通知
     */
    private void sendEmailNotification(String jobName, String description, boolean success, String logContent,
            List<KNDB1010Entity> lessons) {

        // 从数据库邮件管理表提取邮件管理信息
        BatchMailInfo mailInfo = mailDao.selectMailInfo(jobId);

        try {
            if (emailService != null) {
                // 给程序维护者发送邮件
                emailService.sendBatchNotification(mailInfo.getEmailFrom(), mailInfo.getMailToDevloper(),
                        jobName, description, success, logContent);

                // 只有数据真的被修改了才给老师发送。执行失败时数据已经恢复，不发
                if (success && !mailInfo.getEmailToUser().isEmpty()) {
                    emailService.sendBatchNotification(mailInfo.getEmailFrom(), mailInfo.getEmailToUser(),
                            jobName, description, success, buildUserMailContent(lessons));
                }

                logger.info("邮件通知发送完成 - jobName: {}, success: {}", jobName, success);
            } else {
                logger.info("邮件服务未启用，跳过邮件发送 - jobName: {}", jobName);
            }
        } catch (Exception e) {
            logger.error("发送邮件通知时出错 - jobName: {}, error: {}", jobName, e.getMessage(), e);
            // 不要因为邮件发送失败而影响批处理任务的状态
        }
    }

    /**
     * 老师邮件的内容：每节课写一行，课费也改了的写上课费
     */
    private String buildUserMailContent(List<KNDB1010Entity> lessons) {
        StringBuilder content = new StringBuilder();
        content.append("下面的课，级别和学生档案不一致，系统已经改正：").append(System.lineSeparator());
        for (KNDB1010Entity lesson : lessons) {
            content.append("  ").append(lesson.getStuName()).append("：")
                   .append(lesson.getSubjectName()).append(" ").append(lesson.getSchedualDate()).append(" 的课，")
                   .append(lesson.getSubjectSubName()).append(" → ").append(lesson.getNewSubjectSubName());
            if (needsFeeUpdate(lesson)) {
                content.append("，课费 ").append(feeChange(lesson));
            }
            content.append(System.lineSeparator());
        }
        content.append("修改件数：").append(lessons.size()).append(" 节课").append(System.lineSeparator());
        return content.toString();
    }
}
