package fun.bujj.docaicompareserver.model.vo;

import lombok.Builder;
import lombok.Data;

/**
 * Agent 工作台部门分组。
 */
@Data
@Builder
public class AgencyAgentDepartmentVO {
    private String id;
    private String name;
    private String englishName;
    private Integer agentCount;
    private Integer order;
}
