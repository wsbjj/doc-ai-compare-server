package fun.bujj.docaicompareserver.model.vo;

import lombok.Builder;
import lombok.Data;

import java.util.List;

@Data
@Builder
public class AgencyAgentChatSessionDetailVO {
    private AgencyAgentChatSessionVO session;
    private List<AgencyAgentChatTurnVO> turns;
}
