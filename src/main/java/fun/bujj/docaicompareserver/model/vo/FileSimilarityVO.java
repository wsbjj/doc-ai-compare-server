package fun.bujj.docaicompareserver.model.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class FileSimilarityVO {
    private String docId;       // 库中文件的ID
    private String fileName;    // 库中文件的名称
    private Double similarity;  // 聚合后的相似度 (0.0 - 1.0)
    private String matchSnippet;// 匹配到的最相似片段（可选，用于展示）
}
