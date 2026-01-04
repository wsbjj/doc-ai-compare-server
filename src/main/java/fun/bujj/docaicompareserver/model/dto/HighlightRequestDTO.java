package fun.bujj.docaicompareserver.model.dto;

import fun.bujj.docaicompareserver.model.vo.DocCompareResponseVO;
import lombok.Data;

import java.util.List;

// DTO 用于接收前端请求
@Data
public class HighlightRequestDTO {
    private String htmlContent; // 前端第一步拿到的 HTML
    private List<DocCompareResponseVO.SegmentAnalysis> segments; // AI 分析结果
    private String type; // "A" 或 "B"
}
