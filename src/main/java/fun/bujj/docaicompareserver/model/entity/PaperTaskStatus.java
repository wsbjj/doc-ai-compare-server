package fun.bujj.docaicompareserver.model.entity;

import com.baomidou.mybatisplus.annotation.EnumValue;
import com.fasterxml.jackson.annotation.JsonValue;
import lombok.Getter;

/**
 * 论文质检任务状态（存库为字符串）
 */
@Getter
public enum PaperTaskStatus {
    /** 已创建，待处理 */
    PENDING("PENDING"),
    /** 质检中 */
    PROCESSING("PROCESSING"),
    /** 已完成 */
    COMPLETED("COMPLETED"),
    /** 失败 */
    FAILED("FAILED");

    @EnumValue
    @JsonValue
    private final String value;

    PaperTaskStatus(String value) {
        this.value = value;
    }
}
