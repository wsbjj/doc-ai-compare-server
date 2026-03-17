package fun.bujj.docaicompareserver.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import fun.bujj.docaicompareserver.common.Result;
import fun.bujj.docaicompareserver.model.dto.PaperQualityReport;
import fun.bujj.docaicompareserver.model.entity.PaperTask;
import fun.bujj.docaicompareserver.model.vo.PaperTaskVO;
import fun.bujj.docaicompareserver.service.MinioService;
import fun.bujj.docaicompareserver.service.PaperTaskService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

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
        try {
            PaperTask task = paperTaskService.createTask(file);
            if (async) {
                paperTaskService.runCheckAsync(task.getId());
                return Result.success(toVO(task, null, null));
            } else {
                paperTaskService.runCheckSync(task.getId());
                task = paperTaskService.getTask(task.getId());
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
        PaperTask task = paperTaskService.getTask(taskId);
        if (task == null) {
            return Result.error("任务不存在");
        }
        return Result.success(toVO(task, null, null));
    }

    /**
     * 获取质检结果（含报告 JSON 与解析后的 report）
     */
    @GetMapping("/result/{taskId}")
    public Result<PaperTaskVO> getResult(@PathVariable String taskId) {
        PaperTask task = paperTaskService.getTask(taskId);
        if (task == null) {
            return Result.error("任务不存在");
        }
        String downloadUrl = null;
        try {
            downloadUrl = minioService.getPresignedUrl(task.getMinioUrl());
        } catch (Exception ignored) {
        }
        PaperQualityReport report = parseReport(task.getResultJson());
        return Result.success(toVO(task, downloadUrl, report));
    }

    private PaperTaskVO toVO(PaperTask task, String downloadUrl, PaperQualityReport report) {
        return PaperTaskVO.builder()
                .taskId(task.getId())
                .fileName(task.getFileName())
                .status(task.getStatus())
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
