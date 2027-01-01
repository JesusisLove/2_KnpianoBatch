package com.liu.knbatch.tasklet;

import com.liu.knbatch.config.BatchMailInfo;
import com.liu.knbatch.dao.BatchMailConfigDao;
import com.liu.knbatch.dao.KNDB2040Dao;
import com.liu.knbatch.entity.KNDB2040Entity;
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

import java.sql.Date;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * KNDB2040 学生指定月课费金额修正 业务处理任务
 *
 * 业务逻辑（只处理这一个价格区间里的课）：
 * 0. 检查档案表里有没有这次升级的档案。已经有的话，老师选了「强制执行」才继续，并且跳过第 1 步
 * 1. 更新档案表：插入新子科目档案记录（adjusted_date = 起价月1日）
 * 2. 更新课程表：旧级别的课改成新级别
 * 3. 更新课费表：已经产生课费、还没付钱（own_flg=0）的课，课费改成新价格
 *    - lessonType=1（月计划课）且 lsn_fee=0 的第5节保持 0
 * 还没签到的课没有课费，只做第 2 步；已经付了钱的课，老师在画面上勾选了才改级别和课费，支付表不改。
 * 以上处理在同一事务内执行。
 * 执行成功时不发邮件。执行失败时先给程序维护者发执行日志，再给用户发一封说明，告诉用户没有成功、已经通知维护人员。
 *
 * @author Liu
 * @version 1.0.0
 */
@Component
public class KNDB2040Tasklet implements Tasklet {

    private static final Logger logger = LoggerFactory.getLogger(KNDB2040Tasklet.class);
    private static final int LESSON_TYPE_MONTHLY_SCHEDUAL = 1;
    private String jobId = "KNDB2040";

    @Autowired
    private KNDB2040Dao kndb2040Dao;

    @Autowired
    private BatchMailConfigDao mailDao;

    @Autowired(required = false)
    private SimpleEmailService emailService;

    @Override
    @Transactional
    public RepeatStatus execute(StepContribution contribution, ChunkContext chunkContext) throws Exception {
        long startTime = System.currentTimeMillis();
        String batchName = "KNDB2040";
        String description = "学生指定月课费金额修正";
        boolean success = false;
        int updatedCount = 0;
        StringBuilder logContent = new StringBuilder();

        addLog(logContent, "========== " + batchName + " 批处理开始执行 ==========");
        logger.info("========== {} 批处理开始执行 ==========", batchName);

        try {
            // 从 JobParameters 取参数
            Map<String, Object> params = chunkContext.getStepContext().getJobParameters();

            String stuId                = (String) params.get("stuId");
            String subjectId            = (String) params.get("subjectId");
            String newSubjectSubId      = (String) params.get("newSubjectSubId");
            double newLessonFee         = (Double) params.get("newLessonFee");
            double newLessonFeeAdjusted = (Double) params.get("newLessonFeeAdjusted");
            String startYearMonth       = (String) params.get("startYearMonth");
            // 老师是否选了「强制执行」（档案表里已经有这次升级的档案时）
            boolean forceExecute        = Boolean.parseBoolean((String) params.get("forceExecute"));
            // adjusted_date = 起价年月的1日（如 "2026-03" → 2026-03-01）
            Date adjustedDate           = Date.valueOf(startYearMonth + "-01");

            addLog(logContent, "处理参数 - 学生ID: " + stuId + ", 科目ID: " + subjectId
                    + ", 新子科目: " + newSubjectSubId + ", 起价年月: " + startYearMonth);
            logger.info("处理参数 - 学生ID: {}, 科目ID: {}, 新子科目: {}, 起价年月: {}",
                    stuId, subjectId, newSubjectSubId, startYearMonth);

            // 决定实际使用的价格（调整价格优先，未指定则用标准价格）
            double effectivePrice = (newLessonFeeAdjusted > 0) ? newLessonFeeAdjusted : newLessonFee;

            // ------- 检查：档案表里有没有这次升级的档案 -------
            KNDB2040Entity registeredDoc = kndb2040Dao.getRegisteredDocument(
                    stuId, subjectId, newSubjectSubId, adjustedDate);

            if (registeredDoc != null) {
                if (!forceExecute) {
                    // 画面上已经检查过，走到这里说明检查之后档案才被登记。什么都不改，让老师重新操作
                    throw new IllegalStateException("这次升级的档案已经登记过，请重新操作并选择是否强制执行。");
                }
                // 强制执行：跳过 STEP 1，不登记档案。单价用档案里已经登记的价格，不用画面上输入的价格
                effectivePrice = registeredDoc.getNewLessonFeeAdjusted() > 0
                        ? registeredDoc.getNewLessonFeeAdjusted() : registeredDoc.getNewLessonFee();
                addLog(logContent, "STEP 1: 跳过 - 档案已经登记过，强制执行。使用档案里登记的价格: " + effectivePrice);
                logger.info("STEP 1: 跳过 - 档案已经登记过，强制执行。使用档案里登记的价格: {}", effectivePrice);
            } else {
                // ------- STEP 1：更新档案表（INSERT 学生档案新记录） -------
                // 从当前档案取 pay_style / minutes_per_lsn / year_lsn_cnt
                KNDB2040Entity currentDoc = kndb2040Dao.getCurrentSubjectInfo(stuId, subjectId);

                KNDB2040Entity newDoc = new KNDB2040Entity();
                newDoc.setStuId(stuId);
                newDoc.setSubjectId(subjectId);
                newDoc.setNewSubjectSubId(newSubjectSubId);
                newDoc.setAdjustedDate(adjustedDate);
                newDoc.setPayStyle(currentDoc.getPayStyle());
                newDoc.setMinutesPerLsn(currentDoc.getMinutesPerLsn());
                newDoc.setYearLsnCnt(currentDoc.getYearLsnCnt());
                newDoc.setNewLessonFee(newLessonFee);
                newDoc.setNewLessonFeeAdjusted(newLessonFeeAdjusted > 0 ? newLessonFeeAdjusted : 0);

                kndb2040Dao.insertStudentDocument(newDoc);

                addLog(logContent, "STEP 1: 完了 - 登记档案 stu_id=" + stuId + ", 新子科目=" + newSubjectSubId
                        + ", adjusted_date=" + adjustedDate + ", 使用价格=" + effectivePrice);
                logger.info("STEP 1: 完了 - 登记档案 stu_id={}, 新子科目={}, adjusted_date={}, 使用价格={}",
                        stuId, newSubjectSubId, adjustedDate, effectivePrice);
            }

            // ------- 确定价格区间的结束 -------
            // 封闭区间：下一条档案的调整日期（修正到它的前一天）
            // 半封闭区间：null（后面没有新的档案，一直修正到最后）
            Date nextAdjustedDate = kndb2040Dao.getNextAdjustedDate(stuId, subjectId, adjustedDate);
            addLog(logContent, "修正范围: 排课日期从 " + adjustedDate
                    + (nextAdjustedDate != null ? " 到 " + nextAdjustedDate + " 的前一天" : " 开始，一直到最后"));
            logger.info("修正范围: 开始={}, 下一条档案的调整日期={}", adjustedDate, nextAdjustedDate);

            // 老师勾选的已支付课费的课费编号（没有勾选时是空的列表）
            List<String> paidFeeIds = params.entrySet().stream()
                    .filter(entry -> entry.getKey().startsWith("paidFeeId"))
                    .map(entry -> (String) entry.getValue())
                    .collect(Collectors.toList());
            addLog(logContent, "老师勾选的已支付课费: " + (paidFeeIds.isEmpty() ? "没有" : String.join(", ", paidFeeIds)));
            logger.info("老师勾选的已支付课费: {}", paidFeeIds);

            // 取区间里要修正的课：没有课费的课 + 有课费但还没付钱的课 + 老师勾选的已支付的课
            // 老师没有勾选的已支付的课不取出来
            List<KNDB2040Entity> lessonList = kndb2040Dao.getLessonListToFix(
                    stuId, subjectId, adjustedDate, nextAdjustedDate, paidFeeIds);

            int lessonUpdatedCount = 0;
            for (KNDB2040Entity lesson : lessonList) {
                // ------- STEP 2：更新课程表的级别（已经是新级别的不用改） -------
                if (!newSubjectSubId.equals(lesson.getLessonSubjectSubId())) {
                    kndb2040Dao.updateLessonSubjectSubId(lesson.getLessonId(), newSubjectSubId);
                    lessonUpdatedCount++;
                }

                // ------- STEP 3：更新课费表的金额 -------
                // 没有课费（还没签到）：只改级别，不改课费
                if (lesson.getLsnFeeId() == null) {
                    continue;
                }
                // 月计划课（lessonType=1）且 lsn_fee=0 的第5节：课费保持 0
                if (lesson.getLessonType() == LESSON_TYPE_MONTHLY_SCHEDUAL && lesson.getLsnFee() == 0) {
                    continue;
                }
                kndb2040Dao.updateLsnFee(lesson.getLsnFeeId(), lesson.getLessonId(), effectivePrice);
                updatedCount++;
            }

            addLog(logContent, "STEP 2: 完了 - 课程级别更新件数=" + lessonUpdatedCount);
            logger.info("STEP 2: 完了 - 课程级别更新件数={}", lessonUpdatedCount);
            addLog(logContent, "STEP 3: 完了 - 课费修正件数=" + updatedCount);
            logger.info("STEP 3: 完了 - 课费修正件数={}", updatedCount);

            contribution.incrementWriteCount(updatedCount + lessonUpdatedCount);

            success = true;
            logExecutionResult(batchName, "SUCCESS", lessonList.size(), updatedCount, startTime, logContent);

            return RepeatStatus.FINISHED;

        } catch (Exception e) {
            addLog(logContent, "========== " + batchName + " 批处理执行异常 ==========");
            addLog(logContent, "错误信息: " + e.getMessage());
            logger.error("========== {} 批处理执行异常 ==========", batchName, e);

            success = false;
            logExecutionResult(batchName, "ERROR", 0, updatedCount, startTime, logContent);

            sendEmailNotification(batchName, description, success, logContent.toString(),
                    chunkContext.getStepContext().getJobParameters());
            throw e;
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
    private void logExecutionResult(String batchName, String status, int readCount, int writeCount,
                                    long startTime, StringBuilder logContent) {
        long endTime = System.currentTimeMillis();
        long executionTime = endTime - startTime;

        addLog(logContent, "========== " + batchName + " 批处理执行完成 ==========");
        addLog(logContent, "执行状态: " + status);
        addLog(logContent, "修正对象件数: " + readCount);
        addLog(logContent, "实际修正件数: " + writeCount);
        addLog(logContent, "执行时间: " + executionTime + " ms (" + (executionTime / 1000.0) + " 秒)");
        addLog(logContent, "执行结束时间: " + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")));
        addLog(logContent, "================================================");

        logger.info("========== {} 批处理执行完成 ==========", batchName);
        logger.info("执行状态: {}", status);
        logger.info("修正对象件数: {}", readCount);
        logger.info("实际修正件数: {}", writeCount);
        logger.info("执行时间: {} ms ({} 秒)", executionTime, executionTime / 1000.0);
        logger.info("执行结束时间: {}",
                LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")));
        logger.info("================================================");
    }

    /**
     * 发送邮件通知（只在执行失败时调用）
     */
    private void sendEmailNotification(String jobName, String description, boolean success, String logContent,
            Map<String, Object> params) {
        BatchMailInfo mailInfo = mailDao.selectMailInfo(jobId);
        try {
            if (emailService != null) {
                emailService.sendBatchNotification(mailInfo.getEmailFrom(), mailInfo.getMailToDevloper(),
                        jobName, description, success, logContent);

                if (!mailInfo.getEmailToUser().isEmpty()) {
                    emailService.sendBatchNotification(mailInfo.getEmailFrom(), mailInfo.getEmailToUser(),
                            jobName, description, success, buildUserMailContent(description, params));
                }

                logger.info("邮件通知发送完成 - jobName: {}, success: {}", jobName, success);
            } else {
                logger.info("邮件服务未启用，跳过邮件发送 - jobName: {}", jobName);
            }
        } catch (Exception e) {
            logger.error("发送邮件通知时出错 - jobName: {}, error: {}", jobName, e.getMessage(), e);
        }
    }

    /**
     * 执行失败时给用户的邮件内容
     */
    private String buildUserMailContent(String description, Map<String, Object> params) {
        String[] startYearMonth = ((String) params.get("startYearMonth")).split("-");
        int startYear = Integer.parseInt(startYearMonth[0]);
        int startMonth = Integer.parseInt(startYearMonth[1]);
        Map<String, String> names = kndb2040Dao.getNamesForMail((String) params.get("stuId"),
                (String) params.get("subjectId"), (String) params.get("newSubjectSubId"), startYear);

        return "老师您好：\n\n"
                + "您刚才执行的「" + description + "」没有成功，课程级别、课费和学生档案都没有改动。\n\n"
                + "学生：" + names.get("stuName") + "\n"
                + "科目：" + names.get("subjectName") + "\n"
                + "升级后的级别：" + names.get("subjectSubName") + "\n"
                + "起价年月：" + startYear + " 年 " + startMonth + " 月\n\n"
                + "系统已经给维护人员发送了邮件，请他们处理这个问题。\n"
                + "请您稍后再执行一次。如果还是失败，请等维护人员处理好以后再执行。\n";
    }
}
