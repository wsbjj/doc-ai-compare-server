package fun.bujj.docaicompareserver.model.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class DocDiffVO {
    /**
     * 带有差异高亮（红/绿）的 HTML 内容
     */
    private String diffHtml;
}
