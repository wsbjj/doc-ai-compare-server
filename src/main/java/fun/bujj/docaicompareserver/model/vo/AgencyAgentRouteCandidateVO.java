package fun.bujj.docaicompareserver.model.vo;

import lombok.Builder;
import lombok.Data;

/**
 * Agent 自动路由候选项。
 */
@Data
@Builder
public class AgencyAgentRouteCandidateVO {
    private String agentId;
    private String agentName;
    private String departmentName;
    private String emoji;
    private Double confidence;
    private String reason;
}
