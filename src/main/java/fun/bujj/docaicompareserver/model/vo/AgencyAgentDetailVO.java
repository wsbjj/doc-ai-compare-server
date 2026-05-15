package fun.bujj.docaicompareserver.model.vo;

import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.Setter;
import lombok.experimental.SuperBuilder;

/**
 * Agent 工作台详情，包含原始角色 Markdown。
 */
@Getter
@Setter
@SuperBuilder
@EqualsAndHashCode(callSuper = true)
public class AgencyAgentDetailVO extends AgencyAgentSummaryVO {
    private String markdown;
}
