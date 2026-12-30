package com.liu.knbatch.tasklet;

import com.liu.knbatch.config.BatchMailInfo;
import com.liu.knbatch.dao.BatchMailConfigDao;
import com.liu.knbatch.dao.KNDB3020Dao;
import com.liu.knbatch.entity.KNDB3020Entity;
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

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * KNDB3020 年度固定总课时更新 业务处理任务
 *
 * 中途进来的学生，第一年的固定总课时小于 43 节。到了第二年要上一整年，所以每年 1 月 1 日更新成 43 节：
 * 1. 每个学生、每个科目，先用视图取最新的一条档案，再判断要不要更新（按月付费、小于 43 节、在读、前一年度就有档案）。
 *    顺序不能反，否则会改到已经不用的旧级别
 * 2. 日期更晚的档案（老师提前登记的新年度档案），小于 43 节的也一起更新
 * 3. 最新的日期登记了两个级别时，分不出哪一条正在用，不更新，在画面和邮件里提醒
 * 4. 只更新固定总课时，级别和价格不动
 * 5. 只能处理今年。提前执行的话，今年剩下的课会按 43 节判断是否上满
 * 全部更新在同一事务内执行，中途失败时全部恢复。
 *
 * @author Liu
 * @version 1.0.0
 */
@Component
public class KNDB3020Tasklet implements Tasklet {

    private static final Logger logger = LoggerFactory.getLogger(KNDB3020Tasklet.class);
    private static final DateTimeFormatter DATE_FORMATTER = DateTimeFormatter.ofPattern("yyyyMMdd");

    /** 上满一整年的固定总课时 */
    private static final int FULL_YEAR_LSN_CNT = 43;

    private String jobId = "KNDB3020";

    @Autowired
    private KNDB3020Dao kndb3020Dao;
    @Autowired
    private BatchMailConfigDao mailDao;

    @Autowired(required = false)
    private SimpleEmailService emailService;

    @Override
    @Transactional
    public RepeatStatus execute(StepContribution contribution, ChunkContext chunkContext) throws Exception {
        long startTime = System.currentTimeMillis();
        String batchName = "KNDB3020";
        String description = "年度固定总课时更新";

        // 获取作业参数
        String baseDate = (String) chunkContext.getStepContext()
                .getJobParameters().get("baseDate");
        String jobMode = (String) chunkContext.getStepContext()
                .getJobParameters().get("jobMode");

        // 只处理今年。在 try 之前抛出，所以不更新数据，也不发邮件
        // （今年取自 Java 的新加坡时间。1/1 00:40 时 MySQL 是 UTC，还是旧一年，不能用 CURDATE()）
        int year = LocalDate.parse(baseDate, DATE_FORMATTER).getYear();
        int currentYear = LocalDate.now().getYear();
        if (year != currentYear) {
            throw new IllegalArgumentException("KNDB3020 只能处理今年（" + currentYear + "），没有执行");
        }
        LocalDate prevYearEnd = LocalDate.of(year - 1, 12, 31);

        boolean success = false;
        String warning = null; // 同一天登记了两个级别时的警告
        List<String> sameDayLevels = new ArrayList<>(); // 同一天登记的级别，邮件里用红色粗体显示
        List<KNDB3020Entity> docs = new ArrayList<>();
        StringBuilder logContent = new StringBuilder();

        addLog(logContent, "========== " + batchName + " 批处理开始执行 ==========");

        try {
            addLog(logContent, "批处理参数 - 基准日期: " + baseDate + ", 执行模式: " + jobMode
                    + ", 前一年度: " + (year - 1));

            // 步骤1: 最新的日期登记了两个级别的科目，不更新，只提醒
            // （一个级别一条，按「学生＋科目」归在一起）
            Map<String, List<KNDB3020Entity>> sameDaySubjects = kndb3020Dao.getSameDayDocs(prevYearEnd).stream()
                    .collect(Collectors.groupingBy(
                            doc -> doc.getStuName() + " " + doc.getSubjectName() + "（" + doc.getAdjustedDate() + "）",
                            LinkedHashMap::new, Collectors.toList()));
            addLog(logContent, "步骤1: 同一天登记了两个级别的科目: " + sameDaySubjects.size() + " 个");
            for (Map.Entry<String, List<KNDB3020Entity>> subject : sameDaySubjects.entrySet()) {
                addLog(logContent, "  - 不更新，请确认哪一个级别是对的。" + subject.getKey()
                        + "，学生ID: " + subject.getValue().get(0).getStuId());
                // 几个级别上下排在一起，方便比较，所以不加时间戳
                for (KNDB3020Entity doc : subject.getValue()) {
                    String level = "▶ " + levelName(doc) + "，固定总课时 " + doc.getYearLsnCnt() + " 节";
                    sameDayLevels.add(level);
                    logContent.append("        ").append(level).append("\n");
                    logger.info(level);
                }
            }
            if (!sameDaySubjects.isEmpty()) {
                warning = "下面的科目，同一天登记了两个级别，没有更新，请确认档案："
                        + String.join("、", sameDaySubjects.keySet());
                // 手动执行的画面读取后，用黄色显示
                chunkContext.getStepContext().getStepExecution().getJobExecution()
                        .getExecutionContext().putString(KNDB3010Tasklet.WARNING_KEY, warning);
            }

            // 步骤2: 要更新的最新档案，加上同一个科目日期更晚的档案
            for (KNDB3020Entity latest : kndb3020Dao.getDocsToUpdate(prevYearEnd)) {
                docs.add(latest);
                docs.addAll(kndb3020Dao.getLaterDocs(latest.getStuId(), latest.getSubjectId(),
                        latest.getAdjustedDate()));
            }
            addLog(logContent, "步骤2: 固定总课时小于 " + FULL_YEAR_LSN_CNT + " 节、要更新的档案: " + docs.size() + " 条");

            // 步骤3: 按主键一条一条更新
            for (KNDB3020Entity doc : docs) {
                int count = kndb3020Dao.updateYearLsnCnt(doc, FULL_YEAR_LSN_CNT);
                if (count != 1) {
                    throw new IllegalStateException("学生ID " + doc.getStuId() + " 的档案更新件数是 " + count + "，应该是 1");
                }
                addLog(logContent, "  - 学生ID: " + doc.getStuId() + ", 科目: " + doc.getSubjectName()
                        + ", 级别: " + levelName(doc) + ", 变动日期: " + doc.getAdjustedDate()
                        + ", 固定总课时: " + doc.getYearLsnCnt() + " → " + FULL_YEAR_LSN_CNT);
            }
            addLog(logContent, "步骤3: 更新完成: " + docs.size() + " 条");

            success = true;
            logExecutionResult(batchName, "SUCCESS", docs.size(), startTime, logContent);

            return RepeatStatus.FINISHED;

        } catch (Exception e) {
            addLog(logContent, "错误信息: " + e.getMessage());
            addLog(logContent, "这次的修改已经全部恢复");
            logger.error("========== {} 批处理执行异常 ==========", batchName, e);

            logExecutionResult(batchName, "ERROR", 0, startTime, logContent);
            throw e;
        } finally {
            sendEmailNotification(batchName, description, success, logContent.toString(), warning, sameDayLevels, docs);
        }
    }

    /** 级别名称。新年度才有的级别，在 MySQL 切换到新年度以前查不到名称，用子科目ID代替 */
    private String levelName(KNDB3020Entity doc) {
        return doc.getSubjectSubName() != null ? doc.getSubjectSubName() : doc.getSubjectSubId();
    }

    /**
     * 添加日志条目（带时间戳），同时写进系统日志
     */
    private void addLog(StringBuilder logContent, String message) {
        String timestamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
        logContent.append(String.format("[%s] %s\n", timestamp, message));
        logger.info(message);
    }

    /**
     * 记录执行结果日志
     */
    private void logExecutionResult(String batchName, String status, int updatedCount, long startTime,
            StringBuilder logContent) {
        long executionTime = System.currentTimeMillis() - startTime;

        addLog(logContent, "========== " + batchName + " 批处理执行完成 ==========");
        addLog(logContent, "执行状态: " + status);
        addLog(logContent, "更新记录数: " + updatedCount);
        addLog(logContent, "执行时间: " + executionTime + " ms (" + (executionTime / 1000.0) + " 秒)");
    }

    /**
     * 发送邮件通知。程序维护者每次都发；老师只在有档案被更新时发
     */
    private void sendEmailNotification(String jobName, String description, boolean success, String logContent,
            String warning, List<String> sameDayLevels, List<KNDB3020Entity> docs) {

        try {
            // 从数据库邮件管理表提取邮件管理信息
            BatchMailInfo mailInfo = mailDao.selectMailInfo(jobId);

            if (emailService != null) {
                emailService.sendBatchNotification(mailInfo.getEmailFrom(), mailInfo.getMailToDevloper(),
                        jobName, description, success, logContent, warning, null, sameDayLevels);

                if (success && !docs.isEmpty()) {
                    emailService.sendBatchNotification(mailInfo.getEmailFrom(), mailInfo.getEmailToUser(),
                            jobName, description, success, buildUserMailContent(docs));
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
     * 老师邮件的内容：每条档案写一行
     */
    private String buildUserMailContent(List<KNDB3020Entity> docs) {
        StringBuilder content = new StringBuilder();
        content.append("新的一年开始了，下面的学生，一年的固定总课时已经更新成 ").append(FULL_YEAR_LSN_CNT).append(" 节：\n");
        for (KNDB3020Entity doc : docs) {
            content.append("  ").append(doc.getStuName()).append("：")
                   .append(doc.getSubjectName()).append(" ").append(levelName(doc))
                   .append("（").append(doc.getAdjustedDate()).append(" 起），")
                   .append(doc.getYearLsnCnt()).append(" 节 → ").append(FULL_YEAR_LSN_CNT).append(" 节\n");
        }
        content.append("更新件数：").append(docs.size()).append(" 条\n");
        content.append("级别和价格没有变。\n");
        return content.toString();
    }
}
