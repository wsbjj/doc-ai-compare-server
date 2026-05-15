package fun.bujj.docaicompareserver.model.vo;

import lombok.Builder;
import lombok.Data;

import java.util.List;

/**
 * Agent 工作台流式聊天事件。
 */
@Data
@Builder
public class AgencyAgentChatStreamEventVO {
    private String type;
    private String agentId;
    private String agentName;
    private String content;
    private List<AgencyAgentAttachmentVO> attachments;
    private String message;
}
