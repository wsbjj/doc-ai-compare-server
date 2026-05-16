package fun.bujj.docaicompareserver.model.vo;

import lombok.Builder;
import lombok.Data;

import java.util.List;

/**
 * Agent 工作台运行响应。
 */
@Data
@Builder
public class AgencyAgentChatResponseVO {
    private String sessionId;
    private String agentId;
    private String agentName;
    private String content;
    private List<AgencyAgentAttachmentVO> attachments;
}
