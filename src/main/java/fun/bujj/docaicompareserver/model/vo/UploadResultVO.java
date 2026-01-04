package fun.bujj.docaicompareserver.model.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class UploadResultVO {
    private String docId;
    // success 和 message 字段已经在 Result 包装类里了，这里只放核心数据
    // 如果前端非要保留原来的 success 字段，也可以加在这里
}