package fun.bujj.docaicompareserver.controller;

import fun.bujj.docaicompareserver.common.Result;
import fun.bujj.docaicompareserver.common.security.LoginIdProvider;
import fun.bujj.docaicompareserver.model.vo.AgencyAgentChatResponseVO;
import fun.bujj.docaicompareserver.model.vo.AgencyAgentChatSessionDetailVO;
import fun.bujj.docaicompareserver.model.vo.AgencyAgentChatSessionVO;
import fun.bujj.docaicompareserver.model.vo.AgencyAgentChatStreamEventVO;
import fun.bujj.docaicompareserver.model.vo.AgencyAgentDepartmentVO;
import fun.bujj.docaicompareserver.model.vo.AgencyAgentDetailVO;
import fun.bujj.docaicompareserver.model.vo.AgencyAgentSummaryVO;
import fun.bujj.docaicompareserver.service.AgencyAgentChatHistoryService;
import fun.bujj.docaicompareserver.service.AgencyAgentService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import reactor.core.publisher.Flux;

import java.util.List;

/**
 * Agent 工作台接口。
 */
@Slf4j
@RestController
@RequestMapping("/api/agency-agents")
@RequiredArgsConstructor
public class AgencyAgentController {

    private final AgencyAgentService agencyAgentService;
    private final AgencyAgentChatHistoryService chatHistoryService;
    private final LoginIdProvider loginIdProvider;

    @GetMapping("/departments")
    public Result<List<AgencyAgentDepartmentVO>> getDepartments() {
        return Result.success(agencyAgentService.getDepartments());
    }

    @GetMapping("/agents")
    public Result<List<AgencyAgentSummaryVO>> listAgents(
            @RequestParam(value = "departmentId", required = false) String departmentId,
            @RequestParam(value = "keyword", required = false) String keyword) {
        return Result.success(agencyAgentService.listAgents(departmentId, keyword));
    }

    @GetMapping("/agents/{id}")
    public Result<AgencyAgentDetailVO> getAgent(@PathVariable String id) {
        try {
            return Result.success(agencyAgentService.getAgentDetail(id));
        } catch (IllegalArgumentException e) {
            return Result.error(e.getMessage());
        }
    }

    @GetMapping("/chat-sessions")
    public Result<List<AgencyAgentChatSessionVO>> listChatSessions(
            @RequestParam(value = "limit", defaultValue = "50") int limit) {
        String loginId = currentLoginId();
        if (!StringUtils.hasText(loginId)) {
            return Result.unauthorized("请先登录");
        }
        return Result.success(chatHistoryService.listSessionsForOwner(loginId, limit));
    }

    @GetMapping("/chat-sessions/{id}")
    public Result<AgencyAgentChatSessionDetailVO> getChatSession(@PathVariable String id) {
        String loginId = currentLoginId();
        if (!StringUtils.hasText(loginId)) {
            return Result.unauthorized("请先登录");
        }
        AgencyAgentChatSessionDetailVO detail = chatHistoryService.getSessionDetailForOwner(id, loginId);
        if (detail == null) {
            return Result.error("会话不存在或无权查看");
        }
        return Result.success(detail);
    }

    @PostMapping(value = "/agents/{id}/chat", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Result<AgencyAgentChatResponseVO> chat(
            @PathVariable String id,
            @RequestParam(value = "message", required = false) String message,
            @RequestParam(value = "historyJson", required = false) String historyJson,
            @RequestParam(value = "files", required = false) List<MultipartFile> files,
            @RequestParam(value = "sessionId", required = false) String sessionId) {
        String loginId = currentLoginId();
        if (!StringUtils.hasText(loginId)) {
            return Result.unauthorized("请先登录");
        }
        try {
            return Result.success(agencyAgentService.chat(id, message, historyJson, files, loginId, sessionId));
        } catch (IllegalArgumentException e) {
            return Result.error(e.getMessage());
        } catch (Exception e) {
            log.error("Agent 工作台运行失败, id={}", id, e);
            return Result.error("Agent 运行失败: " + e.getMessage());
        }
    }

    @PostMapping(value = "/agents/{id}/chat/stream",
            consumes = MediaType.MULTIPART_FORM_DATA_VALUE,
            produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public ResponseEntity<Flux<AgencyAgentChatStreamEventVO>> chatStream(
            @PathVariable String id,
            @RequestParam(value = "message", required = false) String message,
            @RequestParam(value = "historyJson", required = false) String historyJson,
            @RequestParam(value = "files", required = false) List<MultipartFile> files,
            @RequestParam(value = "sessionId", required = false) String sessionId) {
        String loginId = currentLoginId();
        if (!StringUtils.hasText(loginId)) {
            return unauthorizedStream();
        }
        try {
            return ResponseEntity.ok()
                    .header("X-Accel-Buffering", "no")
                    .header("Cache-Control", "no-cache")
                    .header("Connection", "keep-alive")
                    .contentType(MediaType.TEXT_EVENT_STREAM)
                    .body(agencyAgentService.chatStream(id, message, historyJson, files, loginId, sessionId));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest()
                    .contentType(MediaType.TEXT_EVENT_STREAM)
                    .body(Flux.just(AgencyAgentChatStreamEventVO.builder()
                            .type("ERROR")
                            .message(e.getMessage())
                            .build()));
        } catch (Exception e) {
            log.error("Agent 工作台流式初始化失败, id={}", id, e);
            return ResponseEntity.internalServerError()
                    .contentType(MediaType.TEXT_EVENT_STREAM)
                    .body(Flux.just(AgencyAgentChatStreamEventVO.builder()
                            .type("ERROR")
                            .message("Agent 运行失败: " + e.getMessage())
                            .build()));
        }
    }

    @PostMapping(value = "/auto-chat/stream",
            consumes = MediaType.MULTIPART_FORM_DATA_VALUE,
            produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public ResponseEntity<Flux<AgencyAgentChatStreamEventVO>> autoChatStream(
            @RequestParam(value = "message", required = false) String message,
            @RequestParam(value = "historyJson", required = false) String historyJson,
            @RequestParam(value = "lastAgentId", required = false) String lastAgentId,
            @RequestParam(value = "mentionedAgentId", required = false) String mentionedAgentId,
            @RequestParam(value = "files", required = false) List<MultipartFile> files,
            @RequestParam(value = "sessionId", required = false) String sessionId) {
        String loginId = currentLoginId();
        if (!StringUtils.hasText(loginId)) {
            return unauthorizedStream();
        }
        try {
            return ResponseEntity.ok()
                    .header("X-Accel-Buffering", "no")
                    .header("Cache-Control", "no-cache")
                    .header("Connection", "keep-alive")
                    .contentType(MediaType.TEXT_EVENT_STREAM)
                    .body(agencyAgentService.autoChatStream(message, historyJson, lastAgentId, mentionedAgentId,
                            files, loginId, sessionId));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest()
                    .contentType(MediaType.TEXT_EVENT_STREAM)
                    .body(Flux.just(AgencyAgentChatStreamEventVO.builder()
                            .type("ERROR")
                            .message(e.getMessage())
                            .build()));
        } catch (Exception e) {
            log.error("Agent 工作台自动路由流式初始化失败", e);
            return ResponseEntity.internalServerError()
                    .contentType(MediaType.TEXT_EVENT_STREAM)
                    .body(Flux.just(AgencyAgentChatStreamEventVO.builder()
                            .type("ERROR")
                            .message("Agent 自动路由失败: " + e.getMessage())
                            .build()));
        }
    }

    private String currentLoginId() {
        return loginIdProvider.currentLoginId().orElse(null);
    }

    private ResponseEntity<Flux<AgencyAgentChatStreamEventVO>> unauthorizedStream() {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .contentType(MediaType.TEXT_EVENT_STREAM)
                .body(Flux.just(AgencyAgentChatStreamEventVO.builder()
                        .type("ERROR")
                        .message("请先登录")
                        .build()));
    }
}
