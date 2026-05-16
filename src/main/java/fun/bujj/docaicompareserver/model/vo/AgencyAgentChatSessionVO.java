package fun.bujj.docaicompareserver.model.vo;

import lombok.Builder;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@Builder
public class AgencyAgentChatSessionVO {
    private String id;
    private String title;
    private String routeMode;
    private String displayName;
    private String status;
    private String summary;
    private Integer turnCount;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
