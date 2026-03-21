package fun.bujj.docaicompareserver.model.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 流式传输的统一外壳
 *
 * <p>
 * {@link #traceId} 标识单次 SSE 订阅/一次比对流程，便于前端与日志对齐，避免误以为存在全局“当前比对”状态。
 */
@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class StreamEventDTO {
    /**
     * 单次流式会话 ID（每个 HTTP 连接独立生成），与单例 Bean 无绑定关系。
     */
    private String traceId;

    /**
     * 事件类型：
     * "SUMMARY" -> 包含 globalVectorSimilarity 等统计信息
     * "DETAIL"  -> 包含 SegmentAnalysis 单条详情
     * "ERROR"   -> 包含错误信息
     */
    private String type;

    // 具体的载荷数据（可能是 Summary，也可能是 SegmentAnalysis）
    private Object data;

    public static StreamEventDTO of(String traceId, String type, Object data) {
        return StreamEventDTO.builder().traceId(traceId).type(type).data(data).build();
    }
}