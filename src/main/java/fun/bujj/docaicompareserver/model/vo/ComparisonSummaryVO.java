package fun.bujj.docaicompareserver.model.vo;


import lombok.Builder;
import lombok.Data;

/**
 * 专门用于传输第一阶段的统计信息
 */
@Data
@Builder
public class ComparisonSummaryVO {
    private double globalVectorSimilarity;
    private int totalSimilarSegments;
}
