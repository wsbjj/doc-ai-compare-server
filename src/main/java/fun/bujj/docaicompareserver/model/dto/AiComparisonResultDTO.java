package fun.bujj.docaicompareserver.model.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
public class AiComparisonResultDTO {

    @JsonProperty("index")
    private int index; // 对应第几组片段

    @JsonProperty("similarity_score")
    private int similarityScore; // AI 打分 (0-100)

    @JsonProperty("analysis")
    private String analysis; // 核心差异分析

    @JsonProperty("conclusion")
    private String conclusion; // 性质判断 (如：完全雷同、关键数值修改、逻辑相反)
}