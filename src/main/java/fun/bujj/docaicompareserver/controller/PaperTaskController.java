package fun.bujj.docaicompareserver.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import fun.bujj.docaicompareserver.common.Result;
import fun.bujj.docaicompareserver.common.security.LoginIdProvider;
import fun.bujj.docaicompareserver.model.dto.PaperQualityReport;
import fun.bujj.docaicompareserver.model.entity.PaperTask;
import fun.bujj.docaicompareserver.model.vo.PaperTaskVO;
import fun.bujj.docaicompareserver.service.MinioService;
import fun.bujj.docaicompareserver.service.PaperTaskService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 论文查重/质检接口：提交任务、查询状态、获取报告
 */
@Slf4j
@RestController
@RequestMapping("/api/paper")
@RequiredArgsConstructor
public class PaperTaskController {

    private final PaperTaskService paperTaskService;
    private final MinioService minioService;
    private final ObjectMapper objectMapper;
    private final LoginIdProvider loginIdProvider;

    /**
     * 提交论文质检任务
     *
     * @param file   论文文件（PDF/Word/TXT 等）
     * @param async  是否异步执行：true=立即返回，后台质检；false=同步执行，等待完成后返回
     */
    @PostMapping("/submit")
    public Result<PaperTaskVO> submit(
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "async", defaultValue = "true") boolean async) {
        if (file == null || file.isEmpty()) {
            return Result.error("请上传论文文件");
        }
        String loginId = loginIdProvider.currentLoginId().orElse(null);
        if (!StringUtils.hasText(loginId)) {
            return Result.unauthorized("请先登录后再进行文档质检");
        }
        try {
            PaperTask task = paperTaskService.createTask(file, loginId);
            if (async) {
                paperTaskService.runCheckAsync(task.getId());
                return Result.success(toVO(task, null, null));
            } else {
                paperTaskService.runCheckSync(task.getId());
                task = paperTaskService.getTaskForOwner(task.getId(), loginId);
                String downloadUrl = null;
                try {
                    downloadUrl = minioService.getPresignedUrl(task.getMinioUrl());
                } catch (Exception ignored) {
                }
                return Result.success(toVO(task, downloadUrl, parseReport(task.getResultJson())));
            }
        } catch (Exception e) {
            log.error("提交论文质检失败", e);
            return Result.error("提交失败: " + e.getMessage());
        }
    }

    /**
     * 查询任务状态
     */
    @GetMapping("/status/{taskId}")
    public Result<PaperTaskVO> getStatus(@PathVariable String taskId) {
        String loginId = loginIdProvider.currentLoginId().orElse(null);
        if (!StringUtils.hasText(loginId)) {
            return Result.unauthorized("请先登录");
        }
        PaperTask task = paperTaskService.getTaskForOwner(taskId, loginId);
        if (task == null) {
            return Result.error("任务不存在或无权查看");
        }
        return Result.success(toVO(task, null, null));
    }

    /**
     * 获取质检结果（含报告 JSON 与解析后的 report）
     */
    @GetMapping("/result/{taskId}")
    public Result<PaperTaskVO> getResult(@PathVariable String taskId) {
        String loginId = loginIdProvider.currentLoginId().orElse(null);
        if (!StringUtils.hasText(loginId)) {
            return Result.unauthorized("请先登录");
        }
        PaperTask task = paperTaskService.getTaskForOwner(taskId, loginId);
        if (task == null) {
            return Result.error("任务不存在或无权查看");
        }
        String downloadUrl = null;
        try {
            downloadUrl = minioService.getPresignedUrl(task.getMinioUrl());
        } catch (Exception ignored) {
        }
        PaperQualityReport report = parseReport(task.getResultJson());
        return Result.success(toVO(task, downloadUrl, report));
    }

    /**
     * 获取当前用户某个质检任务的报告 PDF 预签名地址。若历史记录尚未生成 PDF，会在这里补生成。
     */
    @GetMapping("/report/{taskId}/pdf-url")
    public Result<Map<String, String>> getReportPdfUrl(@PathVariable String taskId) {
        String loginId = loginIdProvider.currentLoginId().orElse(null);
        if (!StringUtils.hasText(loginId)) {
            return Result.unauthorized("请先登录");
        }
        PaperTask task = paperTaskService.getTaskForOwner(taskId, loginId);
        if (task == null) {
            return Result.error("任务不存在或无权查看");
        }
        try {
            // Rebuild on explicit report requests so old PDFs pick up the latest template.
            String objectKey = paperTaskService.ensureReportPdfForTask(task, true);
            String fileName = "paper-report-" + task.getId() + ".pdf";
            String viewUrl = minioService.getPresignedUrl(objectKey, 1, "inline; filename=\"" + fileName + "\"");
            String downloadUrl = minioService.getPresignedUrl(objectKey, 1, "attachment; filename=\"" + fileName + "\"");
            Map<String, String> data = new HashMap<>(3);
            data.put("viewUrl", viewUrl);
            data.put("downloadUrl", downloadUrl);
            data.put("objectKey", objectKey);
            return Result.success(data);
        } catch (Exception e) {
            log.warn("获取质检报告 PDF 地址失败: taskId={}", taskId, e);
            return Result.error("获取质检报告 PDF 失败: " + e.getMessage());
        }
    }

    /**
     * 获取当前登录用户的文档质检历史，按创建时间倒序返回。
     */
    @GetMapping("/history")
    public Result<List<PaperTaskVO>> getHistory(@RequestParam(defaultValue = "50") int limit) {
        String loginId = loginIdProvider.currentLoginId().orElse(null);
        if (!StringUtils.hasText(loginId)) {
            return Result.unauthorized("请先登录");
        }
        List<PaperTaskVO> list = paperTaskService.listTasksForOwner(loginId, limit)
                .stream()
                .map(task -> toVO(task, null, parseReport(task.getResultJson())))
                .toList();
        return Result.success(list);
    }

    private PaperTaskVO toVO(PaperTask task, String downloadUrl, PaperQualityReport report) {
        return PaperTaskVO.builder()
                .taskId(task.getId())
                .fileName(task.getFileName())
                .status(task.getStatus())
                .createBy(task.getCreateBy())
                .reportPdfObject(task.getReportPdfObject())
                .stage(task.getStage())
                .progress(task.getProgress())
                .agentStatus(parseAgentStatus(task.getAgentStatusJson()))
                .downloadUrl(downloadUrl)
                .resultJson(task.getResultJson())
                .report(report)
                .createTime(task.getCreateTime())
                .build();
    }

    private PaperQualityReport parseReport(String resultJson) {
        if (resultJson == null || resultJson.isBlank()) return null;
        try {
            return objectMapper.readValue(resultJson, PaperQualityReport.class);
        } catch (Exception e) {
            return null;
        }
    }

    private java.util.Map<String, String> parseAgentStatus(String agentStatusJson) {
        if (agentStatusJson == null || agentStatusJson.isBlank()) {
            return null;
        }
        try {
            @SuppressWarnings("unchecked")
            java.util.Map<String, String> map = objectMapper.readValue(agentStatusJson, java.util.Map.class);
            return map;
        } catch (Exception e) {
            return null;
        }
    }
}
