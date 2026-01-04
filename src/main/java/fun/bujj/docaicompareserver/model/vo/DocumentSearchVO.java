package fun.bujj.docaicompareserver.model.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Map;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class DocumentSearchVO {
    private String content;           // 文本片段内容
    private Map<String, Object> metadata; // 元数据 (文件名、页码、类型等)
    private Double score;             // 相似度得分
}