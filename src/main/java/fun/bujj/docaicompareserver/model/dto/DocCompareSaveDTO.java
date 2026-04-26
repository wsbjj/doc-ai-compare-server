package fun.bujj.docaicompareserver.model.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

@Builder
@Data
@AllArgsConstructor
@NoArgsConstructor
@Schema(description = "文档对比结果保存参数")
public class DocCompareSaveDTO {

    @Schema(description = "基准文档ID", requiredMode = Schema.RequiredMode.REQUIRED)
    private String baseDocId;

    @Schema(description = "对比文档ID", requiredMode = Schema.RequiredMode.REQUIRED)
    private String compareDocId;

    @Schema(description = "相似度 (0-1之间，例如 0.85)", requiredMode = Schema.RequiredMode.REQUIRED)
    private BigDecimal similarity;

    @Schema(description = "风险等级 (HIGH/MEDIUM/LOW)", requiredMode = Schema.RequiredMode.REQUIRED)
    private String riskLevel;

    @Schema(description = "AI 分析摘要/结论")
    private String resultSummary;

    @Schema(description = "处理耗时 (毫秒)")
    private Integer processTimeMs;

    @Schema(description = "本次消耗 Token 数")
    private Integer tokenUsage;

    @Schema(description = "两份文档总字数 (用于自动计算节省工时)")
    private Integer totalWords;

    @Schema(description = "基准文档原始文件名（快照，用于仪表盘；TEMP_ 等未入库 ID 时必填）")
    private String baseFileName;

    @Schema(description = "对比文档原始文件名（快照）")
    private String compareFileName;

    @Schema(description = "操作人学号/工号（与 Sa-Token loginId 一致；流式异步线程须由 Web 层传入）")
    private String createBy;
}