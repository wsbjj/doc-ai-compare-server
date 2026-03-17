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
    /**
     * 处理状态：PROCESSING / READY / FAILED
     * (同步接口可能不返回此字段或为 null)
     */
    private String status;
}