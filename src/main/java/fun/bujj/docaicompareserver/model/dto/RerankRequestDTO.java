package fun.bujj.docaicompareserver.model.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Builder;
import lombok.Data;
import java.util.List;

@Data
@Builder
public class RerankRequestDTO {
    private String model;
    private String query;
    private List<String> documents;

    @JsonProperty("top_n") // 对应 API 字段名
    private Integer topN;

    @JsonProperty("return_documents")
    private Boolean returnDocuments;
}
