package fun.bujj.docaicompareserver.model.vo;

import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.AllArgsConstructor;

/**
 * Agent 工作台运行时附件抽取结果。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgencyAgentAttachmentVO {
    private String fileName;
    private String status;
    private Integer charCount;
    private String message;
}
