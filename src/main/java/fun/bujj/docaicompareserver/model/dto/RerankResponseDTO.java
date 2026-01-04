package fun.bujj.docaicompareserver.model.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;
import java.util.List;

@Data
public class RerankResponseDTO {
    private List<Result> results;

    @Data
    public static class Result {
        private Integer index; // 文档在原列表中的索引

        @JsonProperty("relevance_score")
        private Double relevanceScore; // Rerank 算出的高精度分数
    }
}