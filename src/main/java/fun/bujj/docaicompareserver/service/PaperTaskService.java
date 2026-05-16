package fun.bujj.docaicompareserver.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.core.json.JsonReadFeature;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import fun.bujj.docaicompareserver.mapper.PaperTaskMapper;
import fun.bujj.docaicompareserver.model.dto.PaperAgentOutputsDTO;
import fun.bujj.docaicompareserver.model.dto.PaperQualityReport;
import fun.bujj.docaicompareserver.model.entity.PaperTask;
import fun.bujj.docaicompareserver.model.entity.PaperTaskStatus;
import fun.bujj.docaicompareserver.service.ai.agent.CheckAgentService;
import fun.bujj.docaicompareserver.service.biz.PaperReportPdfService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 论文质检任务服务：创建任务、执行多 Agent 质检、主控汇总、持久化 result_json 与状态。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PaperTaskService {

    private final PaperTaskMapper paperTaskMapper;
    private final MinioService minioService;
    private final CheckAgentService checkAgentService;
    private final ChatClient.Builder chatClientBuilder;
    private final PaperReportPdfService paperReportPdfService;

    private static final ObjectMapper JSON_MAPPER = JsonMapper.builder()
            .enable(JsonReadFeature.ALLOW_UNQUOTED_FIELD_NAMES)
            .enable(JsonReadFeature.ALLOW_SINGLE_QUOTES)
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false)
            .build();

    private static final String MASTER_SYSTEM = "你是论文质检汇总专家。根据「查重」「逻辑」「规范」三个子 Agent 的原始输出，"
            + "汇总为一份统一报告。要求：1) 去除重复或矛盾的建议；2) 按严重程度（HIGH、MEDIUM、LOW）排序改进建议；"
            + "3) 优先告诉用户“哪里有问题、如何修改”，而不是只给一个分数；每条建议要写清楚问题与对策，必要时用 detail 补充依据、范例或注意点；"
            + "4) 输出标准 JSON，且仅输出 JSON，不要 Markdown 代码块或其它说明。"
            + "JSON 结构必须至少包含："
            + "plagiarismLevel(字符串), plagiarismScore(数字), logicScore(数字), complianceScore(数字), overallScore(数字), "
            + "suggestions(数组，每项含 severity=\"HIGH\"|\"MEDIUM\"|\"LOW\", dimension=\"PLAGIARISM\"|\"LOGIC\"|\"COMPLIANCE\", "
            + "problem=具体问题描述(必填，只写现象与依据，不要把「需/应/请」引导的改法只写在本字段), "
            + "suggestion=可执行的修改建议(必填，非空字符串，写清怎么改), detail=可选的补充展开说明)。"
            + "如果可能，请额外输出 sectionIssues(数组)，用于标记具体章节/段落的问题，每项含："
            + "section(字符串，可选), paragraphIndex(数字，可选), dimension(字符串), severity(字符串), "
            + "problem(只写现象), suggestion(可执行改法，必填非空)。";

    /**
     * 创建任务：上传到 MinIO，落库 PENDING，返回任务 ID
     */
    @Transactional(rollbackFor = Exception.class)
    public PaperTask createTask(MultipartFile file) throws Exception {
        return createTask(file, null);
    }

    /**
     * 创建任务：上传到 MinIO，落库 PENDING，并记录创建人用于历史隔离。
     */
    @Transactional(rollbackFor = Exception.class)
    public PaperTask createTask(MultipartFile file, String createBy) throws Exception {
        String minioUrl = minioService.uploadPaperFile(file);
        String fileName = file.getOriginalFilename() != null ? file.getOriginalFilename() : "paper";
        // 初始各 Agent 状态：均为 PENDING
        String initialAgentStatusJson = buildAgentStatusJson("PENDING", "PENDING", "PENDING", "PENDING");
        String normalizedCreateBy = StringUtils.hasText(createBy) ? createBy.trim() : null;
        PaperTask task = PaperTask.builder()
                .id(UUID.randomUUID().toString())
                .fileName(fileName)
                .minioUrl(minioUrl)
                .status(PaperTaskStatus.PENDING)
                .createBy(normalizedCreateBy)
                .stage("UPLOADED")
                .progress(0)
                .agentStatusJson(initialAgentStatusJson)
                .createTime(LocalDateTime.now())
                .build();
        paperTaskMapper.insert(task);
        return task;
    }

    /**
     * 同步执行质检：PROCESSING → 三路 Agent → 主控汇总 → 写 result_json，状态 COMPLETED/FAILED
     */
    @Transactional(rollbackFor = Exception.class)
    public void runCheckSync(String taskId) {
        PaperTask task = paperTaskMapper.selectById(taskId);
        if (task == null) {
            throw new RuntimeException("任务不存在: " + taskId);
        }
        task.setStatus(PaperTaskStatus.PROCESSING);
        task.setStage("PLAGIARISM");
        task.setProgress(20);
        task.setAgentStatusJson(buildAgentStatusJson("RUNNING", "PENDING", "PENDING", "PENDING"));
        paperTaskMapper.updateById(task);

        try {
            PaperAgentOutputsDTO outputs = checkAgentService.runAll(task.getMinioUrl());
            // 三个子 Agent 已执行完成
            task.setStage("REVIEW");
            task.setProgress(80);
            task.setAgentStatusJson(buildAgentStatusJson("DONE", "DONE", "DONE", "RUNNING"));
            paperTaskMapper.updateById(task);

            String reportJson = aggregateAndParseToJson(outputs);
            task.setResultJson(reportJson);
            task.setStatus(PaperTaskStatus.COMPLETED);
            task.setStage("COMPLETED");
            task.setProgress(100);
            task.setAgentStatusJson(buildAgentStatusJson("DONE", "DONE", "DONE", "DONE"));
            try {
                ensureReportPdfForTask(task);
            } catch (Exception pdfError) {
                log.warn("质检报告 PDF 生成或上传失败，不影响任务完成: taskId={}", taskId, pdfError);
            }
        } catch (Exception e) {
            log.error("质检失败: taskId={}", taskId, e);
            task.setStatus(PaperTaskStatus.FAILED);
            task.setStage("FAILED");
            task.setResultJson("{\"error\":\"" + escapeJson(e.getMessage()) + "\"}");
        }
        paperTaskMapper.updateById(task);
    }

    /**
     * 异步执行质检（后台执行，不阻塞接口）
     */
    @Async
    public void runCheckAsync(String taskId) {
        runCheckSync(taskId);
    }

    /**
     * 主控 Prompt：汇总三路输出，要求大模型输出标准 JSON
     */
    private String aggregateAndParseToJson(PaperAgentOutputsDTO outputs) throws Exception {
        String user = String.format(
                "【查重 Agent 输出】\n%s\n\n【逻辑 Agent 输出】\n%s\n\n【规范 Agent 输出】\n%s",
                outputs.getPlagiarismResult(), outputs.getLogicResult(), outputs.getComplianceResult());

        String raw = chatClientBuilder.defaultSystem(MASTER_SYSTEM)
                .build()
                .prompt()
                .user(user)
                .call()
                .content();

        String json = extractFirstJsonObject(raw);
        // 校验可解析为 PaperQualityReport
        JSON_MAPPER.readValue(json, PaperQualityReport.class);
        return json;
    }

    private static String extractFirstJsonObject(String raw) {
        if (raw == null) return "{}";
        String cleaned = raw.replace("```json", "").replace("```", "").trim();
        int start = cleaned.indexOf('{');
        int end = cleaned.lastIndexOf('}');
        if (start == -1 || end == -1 || start > end) return "{}";
        return cleaned.substring(start, end + 1);
    }

    private static String escapeJson(String s) {
        if (s == null) return "";
        return s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", " ");
    }

    /**
     * 构造 agentStatus JSON 字符串，键固定为 plagiarism / logic / compliance / review。
     */
    private static String buildAgentStatusJson(String plagiarism, String logic, String compliance, String review) {
        try {
            Map<String, String> map = new HashMap<>();
            map.put("plagiarism", plagiarism);
            map.put("logic", logic);
            map.put("compliance", compliance);
            map.put("review", review);
            return JSON_MAPPER.writeValueAsString(map);
        } catch (Exception e) {
            return "{\"plagiarism\":\"" + plagiarism + "\",\"logic\":\"" + logic + "\",\"compliance\":\"" + compliance + "\",\"review\":\"" + review + "\"}";
        }
    }

    public PaperTask getTask(String taskId) {
        return paperTaskMapper.selectById(taskId);
    }

    public PaperTask getTaskForOwner(String taskId, String createBy) {
        if (!StringUtils.hasText(taskId) || !StringUtils.hasText(createBy)) {
            return null;
        }
        return paperTaskMapper.selectOne(new LambdaQueryWrapper<PaperTask>()
                .eq(PaperTask::getId, taskId)
                .eq(PaperTask::getCreateBy, createBy.trim()));
    }

    public List<PaperTask> listTasksForOwner(String createBy, int limit) {
        if (!StringUtils.hasText(createBy)) {
            return List.of();
        }
        int safeLimit = Math.max(1, Math.min(limit, 100));
        return paperTaskMapper.selectList(new LambdaQueryWrapper<PaperTask>()
                .eq(PaperTask::getCreateBy, createBy.trim())
                .orderByDesc(PaperTask::getCreateTime)
                .last("LIMIT " + safeLimit));
    }

    public String ensureReportPdfForTask(PaperTask task) throws Exception {
        return ensureReportPdfForTask(task, false);
    }

    public String ensureReportPdfForTask(PaperTask task, boolean forceRegenerate) throws Exception {
        if (task == null) {
            throw new IllegalArgumentException("任务不存在");
        }
        if (!forceRegenerate && StringUtils.hasText(task.getReportPdfObject())) {
            return task.getReportPdfObject().trim();
        }
        if (task.getStatus() != PaperTaskStatus.COMPLETED || !StringUtils.hasText(task.getResultJson())) {
            throw new IllegalStateException("质检报告尚未生成，无法导出 PDF");
        }
        PaperQualityReport report = JSON_MAPPER.readValue(task.getResultJson(), PaperQualityReport.class);
        byte[] pdf = paperReportPdfService.buildPdf(task, report);
        String objectKey = minioService.uploadPaperReportPdf(task.getId(), pdf);
        task.setReportPdfObject(objectKey);
        paperTaskMapper.updateById(task);
        return objectKey;
    }
}
