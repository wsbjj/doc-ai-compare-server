package fun.bujj.docaicompareserver.model.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class DocPreviewVO {
    /**
     * 转换后的 HTML 内容
     */
    private String htmlContent;
}
