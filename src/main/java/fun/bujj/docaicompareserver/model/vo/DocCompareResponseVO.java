package fun.bujj.docaicompareserver.model.vo;


import lombok.Builder;
import lombok.Data;

import java.util.List;

@Data
@Builder
public class DocCompareResponseVO {
    // 宏观向量相似度 (全文平均)
    private double globalVectorSimilarity;

    // 相似片段的总数
    private int totalSimilarSegments;

    // 详细分析列表
    private List<SegmentAnalysis> details;

    @Data
    @Builder
    public static class SegmentAnalysis {
        private int id;                 // 全局序号
        private double vectorScore;     // 向量分
        private int aiScore;            // AI 语义分
        private String textA;           // 原文A片段
        private String textB;           // 原文B片段
        private String analysis;        // AI 分析
        private String conclusion;      // AI 结论
        private String riskLevel;       // 根据分数判断的风险等级
    }
}
