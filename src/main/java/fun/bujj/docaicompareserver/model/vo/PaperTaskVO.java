package fun.bujj.docaicompareserver.model.vo;

import fun.bujj.docaicompareserver.model.dto.PaperQualityReport;
import fun.bujj.docaicompareserver.model.entity.PaperTaskStatus;
import lombok.Builder;
import lombok.Data;

import java.util.Map;

/**
 * 论文质检任务接口返回 VO
 */
@Data
@Builder
public class PaperTaskVO {
    private String taskId;
    private String fileName;
    private PaperTaskStatus status;
    /** 创建人登录标识（学号/工号） */
    private String createBy;
    /** 质检报告 PDF 在 MinIO 中的 object key */
    private String reportPdfObject;

    /** 多 Agent 流程阶段：UPLOADED / OCR / PLAGIARISM / LOGIC / COMPLIANCE / REVIEW / COMPLETED / FAILED */
    private String stage;

    /** 整体进度百分比（0–100），前端可用作进度条 */
    private Integer progress;

    /**
     * 各 Agent 细粒度状态：
     * - plagiarism: 查重 Agent
     * - logic:      逻辑 Agent
     * - compliance: 规范 Agent
     * - review:     汇总 / 自评审 Agent
     * 取值：PENDING / RUNNING / DONE / FAILED
     */
    private Map<String, String> agentStatus;

    /** 完成时可为预签名下载 URL（可选） */
    private String downloadUrl;
    /** 完成时的质检报告 JSON 或解析后的对象 */
    private String resultJson;
    private PaperQualityReport report;
    private java.time.LocalDateTime createTime;
}
