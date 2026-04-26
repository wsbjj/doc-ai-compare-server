package fun.bujj.docaicompareserver.model.entity;

import com.baomidou.mybatisplus.annotation.*;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * <p>
 * 文档对比记录表
 * </p>
 *
 * @author bjj
 * @since 2026-01-08
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@TableName("doc_compare_log")
@Schema(description = "文档对比记录实体")
public class DocCompareLog implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @Schema(description = "主键ID")
    @TableId(value = "id", type = IdType.AUTO) // 对应 PG 的 BIGSERIAL
    private Long id;

    @Schema(description = "基准文档ID (关联 doc_file_record.id)")
    @TableField("base_doc_id")
    private String baseDocId;

    @Schema(description = "对比文档ID (关联 doc_file_record.id)")
    @TableField("compare_doc_id")
    private String compareDocId;

    @Schema(description = "相似度 (例如 0.9825)")
    @TableField("similarity")
    private BigDecimal similarity;

    @Schema(description = "风险等级 (HIGH, MEDIUM, LOW)")
    @TableField("risk_level")
    private String riskLevel;

    @Schema(description = "AI生成的简要结论/风险点摘要")
    @TableField("result_summary")
    private String resultSummary;

    @Schema(description = "AI处理耗时 (毫秒)")
    @TableField("process_time_ms")
    private Integer processTimeMs;

    @Schema(description = "消耗Token数")
    @TableField("token_usage")
    private Integer tokenUsage;

    @Schema(description = "预估节省工时 (小时)")
    @TableField("saved_man_hours")
    private BigDecimal savedManHours;

    @Schema(description = "操作人ID")
    @TableField("create_by")
    private String createBy;

    @Schema(description = "对比时间")
    @TableField(value = "create_time", fill = FieldFill.INSERT) // 插入时自动填充
    private LocalDateTime createTime;

    @Schema(description = "基准文件名 (快照)")
    @TableField("base_file_name")
    private String baseFileName;

    @Schema(description = "对比文件名 (快照)")
    @TableField("compare_file_name")
    private String compareFileName;

    /** MinIO 对象键，如 compare-report/{id}.pdf；为空表示未生成或失败 */
    @Schema(description = "对比报告 PDF 在 MinIO 中的 object key")
    @TableField("report_pdf_object")
    private String reportPdfObject;
}