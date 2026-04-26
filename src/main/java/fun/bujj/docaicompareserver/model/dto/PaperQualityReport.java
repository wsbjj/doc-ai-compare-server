package fun.bujj.docaicompareserver.model.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.Data;

import java.util.List;

/**
 * 论文质检报告 DTO：各维度得分与按严重程度排序的改进建议
 */
@Data
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public class PaperQualityReport {

    /** 查重维度：无/轻度/中度/重度 或 0-100 分 */
    private String plagiarismLevel;
    private Double plagiarismScore;

    /** 逻辑维度得分 0-100 */
    private Double logicScore;

    /** 规范维度得分 0-100 */
    private Double complianceScore;

    /** 综合得分（可选，主控可计算） */
    private Double overallScore;

    /** 汇总后的改进建议，按严重程度排序：高、中、低 */
    private List<ImprovementItem> suggestions;

    /**
     * 分章节/分段问题列表：用于告诉用户「具体哪里不行」以及「如何修改」。
     * 可由汇总 / 自评审 Agent 从各子 Agent 输出中抽取填充。
     */
    private List<SectionIssue> sectionIssues;

    @Data
    public static class ImprovementItem {
        /** 严重程度：HIGH / MEDIUM / LOW */
        private String severity;
        /** 维度：PLAGIARISM / LOGIC / COMPLIANCE */
        private String dimension;
        /** 具体问题：哪里不对（与 suggestion 至少填其一；优先二者都填） */
        private String problem;
        /** 可操作的修改建议：怎么改 */
        private String suggestion;
        /** 补充说明：依据、示例、注意事项等（可选，宜比 suggestion 更细） */
        private String detail;
        /** 兼容旧版：仅有一段文字时由前端拆分展示 */
        private String description;
    }

    @Data
    public static class SectionIssue {
        /** 章节名或段落标题，如 "3.2 研究方法"（可选） */
        private String section;
        /** 段落索引（从 1 开始，可选） */
        private Integer paragraphIndex;
        /** 维度：PLAGIARISM / LOGIC / COMPLIANCE */
        private String dimension;
        /** 严重程度：HIGH / MEDIUM / LOW */
        private String severity;
        /** 问题描述（哪里不行） */
        private String problem;
        /** 修改建议（怎么改） */
        private String suggestion;
    }
}
