package fun.bujj.docaicompareserver.model.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 流式传输的统一外壳
 */
@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class StreamEventDTO {
    /**
     * 事件类型：
     * "SUMMARY" -> 包含 globalVectorSimilarity 等统计信息
     * "DETAIL"  -> 包含 SegmentAnalysis 单条详情
     * "ERROR"   -> 包含错误信息
     */
    private String type;

    // 具体的载荷数据（可能是 Summary，也可能是 SegmentAnalysis）
    private Object data;
}