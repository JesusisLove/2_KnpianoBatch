package com.liu.knbatch.service;

import com.liu.knbatch.config.DeployEnvironment;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMailMessage;
import org.springframework.stereotype.Service;
import org.springframework.web.util.HtmlUtils;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

@Service
@ConditionalOnProperty(prefix = "knbatch.email", name = "enabled", havingValue = "true")
public class SimpleEmailService {
    
    private static final Logger logger = LoggerFactory.getLogger(SimpleEmailService.class);
    
    @Autowired
    private JavaMailSender mailSender;
    
    @Value("${knbatch.email.send-on-success:true}")
    private boolean sendOnSuccess;
    
    @Value("${knbatch.email.send-on-failure:true}")
    private boolean sendOnFailure;

    @Autowired
    private DeployEnvironment deployEnvironment;

    /**
     * 发送批处理执行结果邮件（日志内容直接在邮件正文中）
     *
     * 发件人和收件人必须每次作为参数传进来，不能存成这个类的成员变量：
     * 所有作业共用这一个对象，两个作业同时发邮件时，成员变量会被另一个作业改掉，邮件就会发错人
     *
     * @param fromEmail 发件人邮箱
     * @param toEmails  收件人邮箱，多个时用逗号分隔
     */
    public void sendBatchNotification(String fromEmail, String toEmails, String jobName, String jobDiscription, boolean success, String logContent) {
        sendBatchNotification(fromEmail, toEmails, jobName, jobDiscription, success, logContent, null);
    }

    /**
     * 带警告的批处理通知：warning 不为空时，标题末尾和正文开头标出警告（作业仍算成功）
     */
    public void sendBatchNotification(String fromEmail, String toEmails, String jobName, String jobDiscription, boolean success, String logContent,
            String warning) {
        sendBatchNotification(fromEmail, toEmails, jobName, jobDiscription, success, logContent, warning, null);
    }

    /**
     * 指定执行状态的批处理通知：statusText 不为空时，标题和正文的执行状态用它代替「成功／失败」
     * （如 KNDB4010 停课没有排课。作业本身仍算成功）
     */
    public void sendBatchNotification(String fromEmail, String toEmails, String jobName, String jobDiscription, boolean success, String logContent,
            String warning, String statusText) {
        sendBatchNotification(fromEmail, toEmails, jobName, jobDiscription, success, logContent, warning, statusText, null);
    }

    /**
     * 有红色粗体的批处理通知：正文里包含 redBoldTexts 其中一个的行，整行用红色粗体显示（如 KNDB3020 同一天登记了两个级别）。
     * redBoldTexts 为空时，和以前一样发纯文字的邮件
     */
    public void sendBatchNotification(String fromEmail, String toEmails, String jobName, String jobDiscription, boolean success, String logContent,
            String warning, String statusText, List<String> redBoldTexts) {
        try {
            // 检查必要配置
            if (fromEmail == null || fromEmail.trim().isEmpty() || 
                toEmails == null || toEmails.trim().isEmpty()) {
                logger.warn("邮件配置不完整，跳过邮件发送 - jobName: {}", jobName);
                return;
            }
            
            // 根据配置决定是否发送邮件
            if (!shouldSendEmail(success)) {
                logger.info("根据配置跳过邮件发送 - jobName: {}, success: {}", jobName, success);
                return;
            }
            
            SimpleMailMessage message = new SimpleMailMessage();
            // message.setFrom(fromEmail);

            // 这样设置，用户端看到的是【KNPiano批处理系统】，而不是邮箱地址【liuym7599@gmail.com】
            message.setFrom("观妮的KNBatch系统-邮件自动发送 <" + fromEmail + ">");
            
            // 处理多个收件人 - 支持逗号分隔
            String[] recipients = toEmails.split(",");
            for (int i = 0; i < recipients.length; i++) {
                recipients[i] = recipients[i].trim();
            }
            message.setTo(recipients);
            
            // 设置邮件主题
            // [2026-01-19] 测试环境邮件件名追加环境标识
            String status = statusText != null ? statusText : (success ? "执行成功" : "执行失败");
            String subject;
            if (deployEnvironment.isProduction()) {
                // 本番环境：そのまま
                subject = String.format("[KNBatch] %s %s", jobName, status);
            } else {
                // 测试环境：追加环境标识
                subject = String.format("[KNBatch-%s] %s %s", deployEnvironment.getName(), jobName, status);
            }
            if (warning != null) {
                subject += " 【警告】" + warning;
            }
            message.setSubject(subject);
            
            // 设置邮件正文（直接包含日志内容）
            String emailContent = buildEmailContent(jobName, jobDiscription, success, logContent, warning, statusText);
            message.setText(emailContent);
            
            // 发送邮件
            if (redBoldTexts == null || redBoldTexts.isEmpty()) {
                mailSender.send(message);
            } else {
                // 纯文字的邮件不能显示颜色，所以改用 HTML 格式。收件人、标题和纯文字的邮件相同
                MimeMailMessage htmlMessage = new MimeMailMessage(mailSender.createMimeMessage());
                message.copyTo(htmlMessage);
                htmlMessage.getMimeMessageHelper().setText(toHtml(emailContent, redBoldTexts), true);
                mailSender.send(htmlMessage.getMimeMessage());
            }
            logger.info("邮件发送成功 - jobName: {}, status: {}, recipients: {}", 
                       jobName, status, toEmails);
            
        } catch (Exception e) {
            logger.error("邮件发送失败 - jobName: {}, error: {}", jobName, e.getMessage(), e);
        }
    }
    
    /**
     * 构建邮件正文内容
     */
    private String buildEmailContent(String jobName, String jobDiscription, boolean success, String logContent,
            String warning, String statusText) {
        StringBuilder content = new StringBuilder();
        
        // 邮件头部信息
        content.append("KNPiano 批处理系统执行通知\n");
        content.append("========================================\n\n");

        // 警告（有时放在最前面，避免夹在日志里看不到）
        if (warning != null) {
            content.append("⚠ 警告: ").append(warning).append("\n\n");
        }
        
        // 基本信息
        content.append("任务名称: ").append(jobName).append(" " + jobDiscription).append("\n");
        content.append("执行状态: ").append(statusText != null ? statusText : (success ? "成功" : "失败")).append("\n");
        content.append("执行时间: ").append(LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss EEEE"))).append("\n");

        // content.append("系统环境: 生产环境\n\n");
        content.append(String.format("系统环境: %s\n\n", deployEnvironment.getName()));
        
        // 分隔线
        content.append("执行日志:\n");
        content.append("★----------------------------------------\n");
        
        // 日志内容（直接放在邮件正文中）
        if (logContent != null && !logContent.trim().isEmpty()) {
            content.append(logContent);
        } else {
            content.append("无日志内容");
        }
        
        // 邮件尾部
        content.append("\n★----------------------------------------\n");
        content.append("此邮件由 KNPiano 批处理系统自动发送\n");
        content.append("发送时间: ").append(LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")));
        
        return content.toString();
    }
    
    /**
     * 把纯文字的正文转换成 HTML，包含 redBoldTexts 的行用红色粗体
     */
    private String toHtml(String text, List<String> redBoldTexts) {
        StringBuilder html = new StringBuilder("<html><body>");
        for (String line : text.split("\n", -1)) {
            // 转义特殊字符；空格换成 &nbsp;，否则行首的缩进会消失
            String escaped = HtmlUtils.htmlEscape(line, "UTF-8").replace("  ", "&nbsp;&nbsp;");
            if (redBoldTexts.stream().anyMatch(line::contains)) {
                escaped = "<b style=\"color:#d60000\">" + escaped + "</b>";
            }
            html.append(escaped).append("<br>\n");
        }
        return html.append("</body></html>").toString();
    }

    /**
     * 根据配置决定是否应该发送邮件
     */
    private boolean shouldSendEmail(boolean success) {
        return (success && sendOnSuccess) || (!success && sendOnFailure);
    }
}