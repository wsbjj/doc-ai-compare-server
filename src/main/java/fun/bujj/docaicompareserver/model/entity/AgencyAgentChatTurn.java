package fun.bujj.docaicompareserver.model.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@TableName("agency_agent_chat_turn")
public class AgencyAgentChatTurn {

    @TableId(type = IdType.ASSIGN_UUID)
    private String id;

    @TableField("session_id")
    private String sessionId;

    @TableField("create_by")
    private String createBy;

    @TableField("turn_index")
    private Integer turnIndex;

    @TableField("user_message")
    private String userMessage;

    @TableField("assistant_message")
    private String assistantMessage;

    @TableField("attachments_json")
    private String attachmentsJson;

    @TableField("route_mode")
    private String routeMode;

    @TableField("display_name")
    private String displayName;

    @TableField("manual_agent_id")
    private String manualAgentId;

    @TableField("manual_agent_name")
    private String manualAgentName;

    @TableField("manual_department_name")
    private String manualDepartmentName;

    @TableField("auto_route_agent_id")
    private String autoRouteAgentId;

    @TableField("auto_route_agent_name")
    private String autoRouteAgentName;

    @TableField("auto_route_department_name")
    private String autoRouteDepartmentName;

    @TableField("status")
    private String status;

    @TableField("error_message")
    private String errorMessage;

    @TableField("create_time")
    private LocalDateTime createTime;

    @TableField("update_time")
    private LocalDateTime updateTime;
}
