package fun.bujj.docaicompareserver.model.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.Builder;
import lombok.AllArgsConstructor;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * 论文质检任务实体（查重 + 逻辑 + 规范）
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@TableName("paper_task")
public class PaperTask {

    @TableId(type = IdType.ASSIGN_UUID)
    private String id;

    /** 原始文件名 */
    private String fileName;

    /** MinIO 存储路径（object name），用于下载流与检索 */
    private String minioUrl;

    /** 任务状态 */
    private PaperTaskStatus status;

    /** 质检结果 JSON（PaperQualityReport 序列化） */
    private String resultJson;

    /** 质检报告 PDF 在 MinIO 中的 object key */
    @TableField("report_pdf_object")
    private String reportPdfObject;

    /** 创建人登录标识（学号/工号），用于隔离个人历史记录 */
    @TableField("create_by")
    private String createBy;

    /**
     * 多 Agent 流程阶段（细粒度状态），用于前端步骤条展示：
     * UPLOADED / OCR / PLAGIARISM / LOGIC / COMPLIANCE / REVIEW / COMPLETED / FAILED
     */
    private String stage;

    /**
     * 整体进度百分比（0–100），粗略对应不同阶段：
     * 0：刚创建；20：OCR 完成；40：查重完成；60：逻辑完成；80：规范完成；100：最终汇总完成。
     */
    private Integer progress;

    /**
     * 各 Agent 细粒度状态的 JSON（存库字段），结构形如：
     * {"plagiarism":"PENDING","logic":"PENDING","compliance":"PENDING","review":"PENDING"}
     * 对外通过 VO 映射为 Map<String, String>。
     */
    private String agentStatusJson;

    private LocalDateTime createTime;
}
