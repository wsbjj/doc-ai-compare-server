package fun.bujj.docaicompareserver.model.vo;

import lombok.Builder;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

@Data
@Builder
public class AgencyAgentChatTurnVO {
    private String id;
    private String sessionId;
    private Integer turnIndex;
    private String routeMode;
    private String displayName;
    private String manualAgentId;
    private String manualAgentName;
    private String manualDepartmentName;
    private String autoRouteAgentId;
    private String autoRouteAgentName;
    private String autoRouteDepartmentName;
    private String userMessage;
    private String assistantMessage;
    private List<AgencyAgentAttachmentVO> attachments;
    private String status;
    private String errorMessage;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
