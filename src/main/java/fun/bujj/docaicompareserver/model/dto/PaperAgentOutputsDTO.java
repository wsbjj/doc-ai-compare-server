package fun.bujj.docaicompareserver.model.dto;

import lombok.Builder;
import lombok.Data;

/**
 * 三个质检 Agent 的原始输出，供主控汇总
 */
@Data
@Builder
public class PaperAgentOutputsDTO {
    /** 查重 Agent 输出 */
    private String plagiarismResult;
    /** 逻辑 Agent 输出 */
    private String logicResult;
    /** 规范 Agent 输出 */
    private String complianceResult;
}
