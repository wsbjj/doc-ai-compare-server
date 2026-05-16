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
    private String sessionId;
    private String type;
    private String agentId;
    private String agentName;
    private String departmentName;
    private String emoji;
    private String content;
    private List<AgencyAgentAttachmentVO> attachments;
    private String message;
    private String routeStatus;
    private Double confidence;
    private String reason;
    private String clarificationQuestion;
    private Boolean requiresConfirmation;
    private List<AgencyAgentRouteCandidateVO> candidates;
}
