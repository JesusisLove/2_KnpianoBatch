package com.liu.knbatch.controller;

import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.Job;
import org.springframework.batch.core.JobExecution;
import org.springframework.batch.core.JobParameters;
import org.springframework.batch.core.JobParametersBuilder;
import org.springframework.batch.core.launch.JobLauncher;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;

import com.liu.knbatch.config.BatchJobInfo;
import com.liu.knbatch.config.BatchJobRegistry;
import com.liu.knbatch.dao.BatchJobConfigDao;
import com.liu.knbatch.util.YearEndWeek;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Controller
public class BatchJobConfigController {

    @Autowired
    BatchJobConfigDao batchJobConfigDao;

    @Autowired
    private JobLauncher jobLauncher;

    @Autowired
    private BatchJobRegistry batchJobRegistry;

    @Autowired
    private ApplicationContext applicationContext;

    // 页面加载时显示所有Job信息
    @GetMapping("/batch/job")
    public String list(Model model) {
        Collection<BatchJobInfo> collection = batchJobConfigDao.loadBatchJobs();
        model.addAttribute("jobList", collection);
        return "batch_job_config_list";
    }

    // 检索按钮 - 根据job_id精确查询
    @GetMapping("/batch/job/search")
    public String search(@RequestParam String jobId, Model model) {
        List<BatchJobInfo> searchResults = new ArrayList<>();
        
        if (jobId != null && !jobId.trim().isEmpty()) {
            BatchJobInfo jobInfo = batchJobConfigDao.findByJobId(jobId.trim());
            if (jobInfo != null) {
                searchResults.add(jobInfo);
            }
        
            model.addAttribute("jobList", searchResults);
            model.addAttribute("searchJobId", jobId); // 保持检索条件
        } else {
            Collection<BatchJobInfo> collection = batchJobConfigDao.loadBatchJobs();
            model.addAttribute("jobList", collection);
        }
        return "batch_job_config_list";
    }

    // 追加按钮 - 跳转到新增页面
    @GetMapping("/batch/job/add")
    public String toJobAdd(Model model) {
        return "batch_job_info";
    }

    // 编辑按钮 - 跳转到编辑页面
    @GetMapping("/batch/job/{jobId}")
    public String toJobEdit(@PathVariable("jobId") String jobId, Model model) {
        BatchJobInfo batchJobInfo = batchJobConfigDao.findByJobId(jobId);
        model.addAttribute("selectedJob", batchJobInfo);
        setYearEndWeekRange(model, jobId);
        return "batch_job_info";
    }

    // 自动排课（KNDB4010）的编辑画面，显示最近一次年末年初两个周的日期
    private void setYearEndWeekRange(Model model, String jobId) {
        if (!"KNDB4010".equals(jobId)) {
            return;
        }
        LocalDate today = LocalDate.now();
        int year = today.getYear();
        // 今年的新年第二周已经过完，就显示下一年的
        if (today.isAfter(YearEndWeek.newYearMonday(year).plusDays(13))) {
            year++;
        }
        LocalDate newYearMonday = YearEndWeek.newYearMonday(year);
        LocalDate dec31Monday = LocalDate.of(year - 1, 12, 31).with(DayOfWeek.MONDAY);
        model.addAttribute("newYearWeekRange", dec31Monday + "～" + newYearMonday.plusDays(6));
        model.addAttribute("secondWeekRange", newYearMonday.plusDays(7) + "～" + newYearMonday.plusDays(13));
    }

    // 保存Job信息
    @PostMapping("/batch/job")
    public String executeJobAddEdit(Model model, @ModelAttribute BatchJobInfo batchJobInfo) {
        // 画面数据有效性校验
        if (validateHasError(model, batchJobInfo)) {
            model.addAttribute("selectedJob", batchJobInfo);
            setYearEndWeekRange(model, batchJobInfo.getJobId());
            return "batch_job_info";
        }

        BatchJobInfo jobInfo = batchJobConfigDao.findByJobId(batchJobInfo.getJobId());
        if (jobInfo != null) {
            batchJobConfigDao.updateJobInfo(batchJobInfo);
        } else {
            batchJobConfigDao.insertJobInfo(batchJobInfo);
        }
        return "redirect:/batch/job";
    }

    // 启用状态的开关按钮 - 只修改启用状态，定时执行从下一次开始按新的状态判断
    @PostMapping("/batch/job/{jobId}/enabled")
    @ResponseBody
    public Map<String, Object> updateEnabled(@PathVariable("jobId") String jobId,
            @RequestParam("enabled") boolean enabled) {
        Map<String, Object> result = new HashMap<>();
        result.put("success", batchJobConfigDao.updateEnabled(jobId, enabled) == 1);
        return result;
    }

    // 手动执行 Job
    @PostMapping("/batch/job/{jobId}/run")
    @ResponseBody
    public ResponseEntity<Map<String, Object>> runJob(
            @PathVariable("jobId") String jobId,
            @RequestParam(value = "baseDate", required = false) String baseDate) {

        Map<String, Object> result = new HashMap<>();

        try {
            // 1. 处理基准日期，默认今天
            if (baseDate == null || baseDate.trim().isEmpty()) {
                baseDate = LocalDate.now().format(DateTimeFormatter.ofPattern("yyyyMMdd"));
            }

            // 2. 从注册表获取 Job 信息（逻辑与 KnpianoBatchApplication.executeJob 一致）
            BatchJobInfo jobInfo = batchJobRegistry.getJobInfo(jobId);
            if (jobInfo == null) {
                jobInfo = batchJobConfigDao.findByJobId(jobId);
            }
            if (jobInfo == null) {
                result.put("success", false);
                result.put("message", "作业 " + jobId + " 不存在");
                return ResponseEntity.badRequest().body(result);
            }

            // 3. 获取 Job Bean
            Job job = applicationContext.getBean(jobInfo.getBeanName(), Job.class);

            // 4. 构建 JobParameters（加 timestamp 确保每次可重复执行）
            JobParameters jobParameters = new JobParametersBuilder()
                    .addString("baseDate", baseDate)
                    .addString("jobMode", "MANUAL")
                    .addString("businessModule", jobId)
                    .addLong("timestamp", System.currentTimeMillis())
                    .toJobParameters();

            // 5. 执行（同步执行，作业结束后才返回）
            JobExecution jobExecution = jobLauncher.run(job, jobParameters);

            // 作业内部出错时 run() 不抛异常，只把状态记成 FAILED 等，所以要看状态判断成败
            if (jobExecution.getStatus() != BatchStatus.COMPLETED) {
                List<Throwable> failures = jobExecution.getAllFailureExceptions();
                String reason = failures.isEmpty() ? "" : "：" + failures.get(0).getMessage();
                result.put("success", false);
                result.put("message", jobId + " 执行失败 (status=" + jobExecution.getStatus() + ")" + reason);
                return ResponseEntity.ok(result);
            }

            result.put("success", true);
            result.put("message", jobId + " 执行完成 (baseDate=" + baseDate + ")");
            // 作业交回的警告（作业放在 ExecutionContext 的 warningMessage 里，如 KNDB3010 来源年度没有记录），
            // 画面上用警告样式显示；没有警告的作业不受影响
            if (jobExecution.getExecutionContext().containsKey("warningMessage")) {
                result.put("warning", jobExecution.getExecutionContext().getString("warningMessage"));
                // 作业指定了标题时（如 KNDB4010 停课没有排课），用它代替「执行完成」，避免误会
                if (jobExecution.getExecutionContext().containsKey("warningTitle")) {
                    result.put("message", jobExecution.getExecutionContext().getString("warningTitle"));
                }
            }
            return ResponseEntity.ok(result);

        } catch (Exception e) {
            result.put("success", false);
            result.put("message", "执行失败: " + e.getMessage());
            return ResponseEntity.status(500).body(result);
        }
    }

    // 数据校验
    private boolean validateHasError(Model model, BatchJobInfo batchJobInfo) {
        boolean hasError = false;
        List<String> msgList = new ArrayList<String>();
        hasError = inputDataHasError(batchJobInfo, msgList);
        
        if (hasError) {
            model.addAttribute("errorMessageList", msgList);
        }
        return hasError;
    }

    // 输入数据校验
    private boolean inputDataHasError(BatchJobInfo batchJobInfo, List<String> msgList) {
        if (batchJobInfo.getJobId() == null || batchJobInfo.getJobId().trim().isEmpty()) {
            msgList.add("请输入作业ID");
        }
        
        if (batchJobInfo.getBeanName() == null || batchJobInfo.getBeanName().trim().isEmpty()) {
            msgList.add("请输入作业名称");
        }
        
        if (batchJobInfo.getDescription() == null || batchJobInfo.getDescription().trim().isEmpty()) {
            msgList.add("请输入作业描述");
        }
        
        if (batchJobInfo.getCronExpression() == null || batchJobInfo.getCronExpression().trim().isEmpty()) {
            msgList.add("请输入Cron表达式");
        }
        
        return (msgList.size() != 0);
    }
}