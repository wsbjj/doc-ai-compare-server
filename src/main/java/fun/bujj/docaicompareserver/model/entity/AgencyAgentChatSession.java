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
@TableName("agency_agent_chat_session")
public class AgencyAgentChatSession {

    @TableId(type = IdType.ASSIGN_UUID)
    private String id;

    @TableField("create_by")
    private String createBy;

    @TableField("title")
    private String title;

    @TableField("route_mode")
    private String routeMode;

    @TableField("display_name")
    private String displayName;

    @TableField("status")
    private String status;

    @TableField("summary")
    private String summary;

    @TableField("turn_count")
    private Integer turnCount;

    @TableField("create_time")
    private LocalDateTime createTime;

    @TableField("update_time")
    private LocalDateTime updateTime;
}
