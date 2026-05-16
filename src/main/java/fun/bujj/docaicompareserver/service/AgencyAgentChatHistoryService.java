package fun.bujj.docaicompareserver.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import fun.bujj.docaicompareserver.mapper.AgencyAgentChatSessionMapper;
import fun.bujj.docaicompareserver.mapper.AgencyAgentChatTurnMapper;
import fun.bujj.docaicompareserver.model.entity.AgencyAgentChatSession;
import fun.bujj.docaicompareserver.model.entity.AgencyAgentChatTurn;
import fun.bujj.docaicompareserver.model.vo.AgencyAgentAttachmentVO;
import fun.bujj.docaicompareserver.model.vo.AgencyAgentChatSessionDetailVO;
import fun.bujj.docaicompareserver.model.vo.AgencyAgentChatSessionVO;
import fun.bujj.docaicompareserver.model.vo.AgencyAgentChatTurnVO;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class AgencyAgentChatHistoryService extends ServiceImpl<AgencyAgentChatSessionMapper, AgencyAgentChatSession> {

    public static final String ROUTE_MODE_MANUAL = "MANUAL";
    public static final String ROUTE_MODE_AUTO = "AUTO";
    public static final String STATUS_RUNNING = "RUNNING";
    public static final String STATUS_DONE = "DONE";
    public static final String STATUS_FAILED = "FAILED";
    public static final String AUTO_ROUTE_DISPLAY_NAME = "自动路由模式";

    private static final int MAX_TITLE_CHARS = 48;
    private static final int MAX_SUMMARY_CHARS = 120;

    private final AgencyAgentChatTurnMapper turnMapper;
    private final ObjectMapper objectMapper;

    @Transactional
    public TurnContext startManualTurn(String createBy, String sessionId, String userMessage,
            List<AgencyAgentAttachmentVO> attachments, String agentId, String agentName, String departmentName) {
        return startTurn(createBy, sessionId, userMessage, attachments, ROUTE_MODE_MANUAL,
                safeText(agentName, "Agent"), agentId, agentName, departmentName);
    }

    @Transactional
    public TurnContext startAutoTurn(String createBy, String sessionId, String userMessage,
            List<AgencyAgentAttachmentVO> attachments) {
        return startTurn(createBy, sessionId, userMessage, attachments, ROUTE_MODE_AUTO,
                AUTO_ROUTE_DISPLAY_NAME, null, null, null);
    }

    public void recordAutoRouteAgent(TurnContext context, String agentId, String agentName, String departmentName) {
        if (context == null || !StringUtils.hasText(context.getTurnId())) {
            return;
        }
        AgencyAgentChatTurn update = new AgencyAgentChatTurn();
        update.setId(context.getTurnId());
        update.setAutoRouteAgentId(trimToNull(agentId));
        update.setAutoRouteAgentName(trimToNull(agentName));
        update.setAutoRouteDepartmentName(trimToNull(departmentName));
        update.setUpdateTime(LocalDateTime.now());
        turnMapper.updateById(update);
    }

    @Transactional
    public void completeTurn(TurnContext context, String assistantMessage, String status, String errorMessage) {
        if (context == null || context.isFinalized()) {
            return;
        }
        String normalizedStatus = STATUS_FAILED.equals(status) ? STATUS_FAILED : STATUS_DONE;
        LocalDateTime now = LocalDateTime.now();
        String assistant = trimToEmpty(assistantMessage);
        String error = trimToNull(errorMessage);

        AgencyAgentChatTurn turnUpdate = new AgencyAgentChatTurn();
        turnUpdate.setId(context.getTurnId());
        turnUpdate.setAssistantMessage(assistant);
        turnUpdate.setStatus(normalizedStatus);
        turnUpdate.setErrorMessage(error);
        turnUpdate.setUpdateTime(now);
        turnMapper.updateById(turnUpdate);

        AgencyAgentChatSession sessionUpdate = new AgencyAgentChatSession();
        sessionUpdate.setId(context.getSessionId());
        sessionUpdate.setStatus(normalizedStatus);
        sessionUpdate.setSummary(buildSummary(assistant, error, context.getUserMessage()));
        sessionUpdate.setUpdateTime(now);
        updateById(sessionUpdate);
        context.setFinalized(true);
    }

    public List<AgencyAgentChatSessionVO> listSessionsForOwner(String createBy, int limit) {
        if (!StringUtils.hasText(createBy)) {
            return List.of();
        }
        int cappedLimit = Math.max(1, Math.min(limit, 100));
        return list(new LambdaQueryWrapper<AgencyAgentChatSession>()
                .eq(AgencyAgentChatSession::getCreateBy, createBy.trim())
                .orderByDesc(AgencyAgentChatSession::getUpdateTime)
                .last("LIMIT " + cappedLimit))
                .stream()
                .map(session -> toSessionVO(session, findFirstTurn(session.getId(), createBy.trim())))
                .toList();
    }

    public AgencyAgentChatSessionDetailVO getSessionDetailForOwner(String sessionId, String createBy) {
        if (!StringUtils.hasText(sessionId) || !StringUtils.hasText(createBy)) {
            return null;
        }
        AgencyAgentChatSession session = getOne(new LambdaQueryWrapper<AgencyAgentChatSession>()
                .eq(AgencyAgentChatSession::getId, sessionId.trim())
                .eq(AgencyAgentChatSession::getCreateBy, createBy.trim()));
        if (session == null) {
            return null;
        }
        List<AgencyAgentChatTurn> turnEntities = turnMapper.selectList(new LambdaQueryWrapper<AgencyAgentChatTurn>()
                        .eq(AgencyAgentChatTurn::getSessionId, session.getId())
                        .eq(AgencyAgentChatTurn::getCreateBy, createBy.trim())
                        .orderByAsc(AgencyAgentChatTurn::getTurnIndex));
        List<AgencyAgentChatTurnVO> turns = turnEntities
                .stream()
                .map(this::toTurnVO)
                .toList();
        return AgencyAgentChatSessionDetailVO.builder()
                .session(toSessionVO(session, turnEntities.isEmpty() ? null : turnEntities.get(0)))
                .turns(turns)
                .build();
    }

    private TurnContext startTurn(String createBy, String sessionId, String userMessage,
            List<AgencyAgentAttachmentVO> attachments, String routeMode, String displayName,
            String manualAgentId, String manualAgentName, String manualDepartmentName) {
        if (!StringUtils.hasText(createBy)) {
            throw new IllegalArgumentException("请先登录");
        }
        String owner = createBy.trim();
        LocalDateTime now = LocalDateTime.now();
        AgencyAgentChatSession session = resolveSession(owner, sessionId, userMessage, attachments,
                routeMode, displayName, now);
        int turnIndex = nextTurnIndex(session.getId(), owner);
        String turnId = UUID.randomUUID().toString();

        AgencyAgentChatTurn turn = AgencyAgentChatTurn.builder()
                .id(turnId)
                .sessionId(session.getId())
                .createBy(owner)
                .turnIndex(turnIndex)
                .userMessage(trimToEmpty(userMessage))
                .assistantMessage("")
                .attachmentsJson(writeAttachments(attachments))
                .routeMode(routeMode)
                .displayName(displayName)
                .manualAgentId(trimToNull(manualAgentId))
                .manualAgentName(trimToNull(manualAgentName))
                .manualDepartmentName(trimToNull(manualDepartmentName))
                .status(STATUS_RUNNING)
                .createTime(now)
                .updateTime(now)
                .build();
        turnMapper.insert(turn);

        AgencyAgentChatSession sessionUpdate = new AgencyAgentChatSession();
        sessionUpdate.setId(session.getId());
        sessionUpdate.setStatus(STATUS_RUNNING);
        sessionUpdate.setSummary(preview(trimToEmpty(userMessage), MAX_SUMMARY_CHARS));
        sessionUpdate.setTurnCount(turnIndex);
        sessionUpdate.setUpdateTime(now);
        updateById(sessionUpdate);

        TurnContext context = new TurnContext();
        context.setSessionId(session.getId());
        context.setTurnId(turnId);
        context.setRouteMode(routeMode);
        context.setDisplayName(displayName);
        context.setUserMessage(trimToEmpty(userMessage));
        return context;
    }

    private AgencyAgentChatSession resolveSession(String createBy, String sessionId, String userMessage,
            List<AgencyAgentAttachmentVO> attachments, String routeMode, String displayName, LocalDateTime now) {
        String normalizedSessionId = trimToNull(sessionId);
        if (normalizedSessionId != null) {
            AgencyAgentChatSession existing = getOne(new LambdaQueryWrapper<AgencyAgentChatSession>()
                    .eq(AgencyAgentChatSession::getId, normalizedSessionId)
                    .eq(AgencyAgentChatSession::getCreateBy, createBy));
            if (existing == null) {
                throw new IllegalArgumentException("会话不存在或无权访问");
            }
            return existing;
        }

        AgencyAgentChatSession created = AgencyAgentChatSession.builder()
                .id(UUID.randomUUID().toString())
                .createBy(createBy)
                .title(buildTitle(userMessage, attachments))
                .routeMode(routeMode)
                .displayName(displayName)
                .status(STATUS_RUNNING)
                .summary(preview(trimToEmpty(userMessage), MAX_SUMMARY_CHARS))
                .turnCount(0)
                .createTime(now)
                .updateTime(now)
                .build();
        save(created);
        return created;
    }

    private int nextTurnIndex(String sessionId, String createBy) {
        Long count = turnMapper.selectCount(new LambdaQueryWrapper<AgencyAgentChatTurn>()
                .eq(AgencyAgentChatTurn::getSessionId, sessionId)
                .eq(AgencyAgentChatTurn::getCreateBy, createBy));
        return count == null ? 1 : count.intValue() + 1;
    }

    private AgencyAgentChatTurn findFirstTurn(String sessionId, String createBy) {
        return turnMapper.selectOne(new LambdaQueryWrapper<AgencyAgentChatTurn>()
                .eq(AgencyAgentChatTurn::getSessionId, sessionId)
                .eq(AgencyAgentChatTurn::getCreateBy, createBy)
                .orderByAsc(AgencyAgentChatTurn::getTurnIndex)
                .last("LIMIT 1"));
    }

    private AgencyAgentChatSessionVO toSessionVO(AgencyAgentChatSession session, AgencyAgentChatTurn firstTurn) {
        String routeMode = firstTurn == null
                ? session.getRouteMode()
                : safeText(firstTurn.getRouteMode(), session.getRouteMode());
        String displayName = firstTurn == null
                ? session.getDisplayName()
                : safeText(firstTurn.getDisplayName(), session.getDisplayName());
        return AgencyAgentChatSessionVO.builder()
                .id(session.getId())
                .title(session.getTitle())
                .routeMode(routeMode)
                .displayName(displayName)
                .status(session.getStatus())
                .summary(session.getSummary())
                .turnCount(session.getTurnCount())
                .createTime(session.getCreateTime())
                .updateTime(session.getUpdateTime())
                .build();
    }

    private AgencyAgentChatTurnVO toTurnVO(AgencyAgentChatTurn turn) {
        return AgencyAgentChatTurnVO.builder()
                .id(turn.getId())
                .sessionId(turn.getSessionId())
                .turnIndex(turn.getTurnIndex())
                .routeMode(turn.getRouteMode())
                .displayName(turn.getDisplayName())
                .manualAgentId(turn.getManualAgentId())
                .manualAgentName(turn.getManualAgentName())
                .manualDepartmentName(turn.getManualDepartmentName())
                .autoRouteAgentId(turn.getAutoRouteAgentId())
                .autoRouteAgentName(turn.getAutoRouteAgentName())
                .autoRouteDepartmentName(turn.getAutoRouteDepartmentName())
                .userMessage(turn.getUserMessage())
                .assistantMessage(turn.getAssistantMessage())
                .attachments(readAttachments(turn.getAttachmentsJson()))
                .status(turn.getStatus())
                .errorMessage(turn.getErrorMessage())
                .createTime(turn.getCreateTime())
                .updateTime(turn.getUpdateTime())
                .build();
    }

    private String writeAttachments(List<AgencyAgentAttachmentVO> attachments) {
        if (attachments == null || attachments.isEmpty()) {
            return "[]";
        }
        try {
            return objectMapper.writeValueAsString(attachments);
        } catch (Exception e) {
            log.warn("序列化 Agent 附件摘要失败", e);
            return "[]";
        }
    }

    private List<AgencyAgentAttachmentVO> readAttachments(String json) {
        if (!StringUtils.hasText(json)) {
            return List.of();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<List<AgencyAgentAttachmentVO>>() {});
        } catch (Exception e) {
            log.warn("解析 Agent 附件摘要失败", e);
            return List.of();
        }
    }

    private String buildTitle(String userMessage, List<AgencyAgentAttachmentVO> attachments) {
        String message = trimToNull(userMessage);
        if (message != null) {
            return preview(message, MAX_TITLE_CHARS);
        }
        if (attachments != null && !attachments.isEmpty()) {
            String fileName = trimToNull(attachments.get(0).getFileName());
            if (fileName != null) {
                return preview("附件：" + fileName, MAX_TITLE_CHARS);
            }
        }
        return "Agent 工作台会话";
    }

    private String buildSummary(String assistantMessage, String errorMessage, String userMessage) {
        String error = trimToNull(errorMessage);
        if (error != null) {
            return preview("运行失败：" + error, MAX_SUMMARY_CHARS);
        }
        String assistant = trimToNull(assistantMessage);
        if (assistant != null) {
            return preview(assistant, MAX_SUMMARY_CHARS);
        }
        return preview(trimToEmpty(userMessage), MAX_SUMMARY_CHARS);
    }

    private String preview(String text, int maxChars) {
        String normalized = trimToEmpty(text)
                .replace('\r', '\n')
                .replaceAll("\\s+", " ")
                .trim();
        if (normalized.isEmpty()) {
            return "暂无内容";
        }
        return normalized.length() > maxChars ? normalized.substring(0, maxChars) + "..." : normalized;
    }

    private String safeText(String text, String fallback) {
        String normalized = trimToNull(text);
        return normalized == null ? fallback : normalized;
    }

    private String trimToEmpty(String text) {
        return text == null ? "" : text.trim();
    }

    private String trimToNull(String text) {
        if (!StringUtils.hasText(text)) {
            return null;
        }
        return text.trim();
    }

    @Data
    public static class TurnContext {
        private String sessionId;
        private String turnId;
        private String routeMode;
        private String displayName;
        private String userMessage;
        private boolean finalized;
    }
}
