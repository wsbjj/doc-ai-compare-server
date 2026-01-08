package fun.bujj.docaicompareserver.common.constant;

import lombok.Getter;

@Getter
public enum RiskLevelEnum {
    HIGH("HIGH", "高风险"),
    MEDIUM("MEDIUM", "中等风险"),
    LOW("LOW", "低风险");

    private final String code;
    private final String desc;

    RiskLevelEnum(String code, String desc) {
        this.code = code;
        this.desc = desc;
    }
}