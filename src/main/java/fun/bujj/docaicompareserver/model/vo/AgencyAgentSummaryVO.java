package fun.bujj.docaicompareserver.model.vo;

import lombok.Data;
import lombok.experimental.SuperBuilder;

/**
 * Agent 工作台列表项。
 */
@Data
@SuperBuilder
public class AgencyAgentSummaryVO {
    private String id;
    private String name;
    private String description;
    private String departmentId;
    private String departmentName;
    private String departmentEnglishName;
    private String sourceType;
    private String emoji;
    private String color;
    private String sourcePath;
    private Integer order;
}
