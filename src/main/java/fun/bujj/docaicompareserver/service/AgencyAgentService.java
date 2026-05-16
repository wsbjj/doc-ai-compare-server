package fun.bujj.docaicompareserver.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import fun.bujj.docaicompareserver.model.vo.AgencyAgentAttachmentVO;
import fun.bujj.docaicompareserver.model.vo.AgencyAgentChatResponseVO;
import fun.bujj.docaicompareserver.model.vo.AgencyAgentChatStreamEventVO;
import fun.bujj.docaicompareserver.model.vo.AgencyAgentDepartmentVO;
import fun.bujj.docaicompareserver.model.vo.AgencyAgentDetailVO;
import fun.bujj.docaicompareserver.model.vo.AgencyAgentRouteCandidateVO;
import fun.bujj.docaicompareserver.model.vo.AgencyAgentSummaryVO;
import jakarta.annotation.PostConstruct;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.converter.BeanOutputConverter;
import org.springframework.ai.document.Document;
import org.springframework.ai.reader.tika.TikaDocumentReader;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.multipart.MultipartFile;
import reactor.core.publisher.Flux;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.SocketException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Agent 工作台内置角色库服务。
 *
 * <p>角色资产来自 agency-agents-zh 的静态快照，随后端一起发布，不依赖运行时网络。</p>
 */
@Slf4j
@Service
public class AgencyAgentService {

    private static final String INDEX_RESOURCE = "agency-agents/index.json";
    private static final int MAX_ATTACHMENT_CHARS_PER_FILE = 8_000;
    private static final int MAX_ATTACHMENT_CHARS_TOTAL = 20_000;
    private static final int MAX_HISTORY_CHARS = 6_000;
    private static final int MAX_ROUTER_HISTORY_CHARS = 3_000;
    private static final int ROUTER_MAX_ATTEMPTS = 3;
    private static final int ROUTER_CANDIDATE_LIMIT = 10;
    private static final double ROUTE_CONFIDENCE_THRESHOLD = 0.72;
    private static final double ROUTE_MIN_CONFIDENCE_GAP = 0.08;
    private static final double ROUTE_MIN_PREFILTER_SCORE = 2.0;
    private static final String ATTACHMENT_TRUNCATED_MARKER = "\n\n[附件内容过长，已截取部分文本]";
    private static final String ROUTE_STATUS_MATCHED = "MATCHED";
    private static final String ROUTE_STATUS_NEEDS_CLARIFICATION = "NEEDS_CLARIFICATION";
    private static final String ROUTE_STATUS_WORKBENCH_HELP = "WORKBENCH_HELP";
    private static final String ROUTE_STATUS_DIRECT_REPLY = "DIRECT_REPLY";
    private static final Set<String> VALID_ROUTE_STATUSES = Set.of(
            ROUTE_STATUS_MATCHED,
            ROUTE_STATUS_NEEDS_CLARIFICATION,
            ROUTE_STATUS_WORKBENCH_HELP,
            ROUTE_STATUS_DIRECT_REPLY);
    private static final Set<String> WORKBENCH_HELP_EXACT_MESSAGES = Set.of(
            "帮助",
            "help",
            "usage",
            "怎么用",
            "如何使用",
            "使用方法",
            "新手帮助",
            "有哪些agent",
            "有什么agent",
            "agent列表",
            "智能体列表",
            "有哪些智能体",
            "有什么智能体",
            "有哪些助手",
            "有哪些功能",
            "有什么功能",
            "有哪些能力",
            "有什么能力",
            "你是谁",
            "whoareyou",
            "whatcanyoudo",
            "howtouse");
    private static final List<String> WORKBENCH_HELP_MESSAGE_FRAGMENTS = List.of(
            "你可以做什么",
            "你能做什么",
            "你会做什么",
            "你可以做些什么",
            "你能干什么",
            "你会什么",
            "你是干什么的",
            "你有什么功能",
            "你有哪些功能",
            "你有什么能力",
            "你有哪些能力",
            "这里可以做什么",
            "这里能做什么",
            "这个系统能做什么",
            "这个工作台能做什么",
            "有哪些agent",
            "有什么agent",
            "可用agent",
            "agent工作台是什么",
            "agent工作台怎么用",
            "工作台怎么用",
            "如何使用工作台",
            "自动路由是什么",
            "什么是自动路由",
            "自动路由模式是什么",
            "自动路由怎么用",
            "怎么使用自动路由",
            "如何使用自动路由",
            "自动匹配是什么",
            "自动匹配agent",
            "whatcanyoudo",
            "whoareyou",
            "availableagents",
            "listagents",
            "whatagents",
            "howtouseagentworkbench",
            "whatisautoroute",
            "autoroutehelp");
    private static final List<String> WORKBENCH_HELP_TASK_MARKERS = List.of(
            "帮我写",
            "帮我生成",
            "帮我做",
            "帮我设计",
            "帮我检查",
            "帮我分析",
            "帮我总结",
            "帮我优化",
            "帮我实现",
            "帮我创建",
            "帮我制作",
            "请写",
            "请生成",
            "请设计",
            "写一份",
            "生成一份",
            "设计一个",
            "做一个",
            "创建一个",
            "制作一个",
            "撰写",
            "润色",
            "改写",
            "翻译");
    private static final Set<String> DIRECT_REPLY_EXACT_MESSAGES = Set.of(
            "你好",
            "您好",
            "hello",
            "hi",
            "hey",
            "哈喽",
            "嗨",
            "在吗",
            "在不在",
            "谢谢",
            "感谢",
            "多谢",
            "辛苦了",
            "thankyou",
            "thanks",
            "thx",
            "再见",
            "拜拜",
            "bye",
            "goodbye",
            "好的",
            "好",
            "ok",
            "okay",
            "收到",
            "明白",
            "嗯");
    private static final List<String> DIRECT_REPLY_MESSAGE_FRAGMENTS = List.of(
            "早上好",
            "上午好",
            "下午好",
            "晚上好",
            "你好呀",
            "您好呀");
    private static final List<RouteKeywordRule> ROUTE_KEYWORD_RULES = List.of(
            new RouteKeywordRule(
                    List.of("vue", "react", "angular", "前端", "页面", "界面", "组件", "css", "html", "登录页", "web"),
                    List.of("frontend", "前端", "web", "vue", "react", "angular", "ui", "css", "html"),
                    4.0),
            new RouteKeywordRule(
                    List.of("后端", "接口", "api", "数据库", "数据表", "表结构", "服务端", "spring", "java", "mysql", "postgresql"),
                    List.of("backend", "后端", "api", "数据库", "服务端", "架构", "database", "spring", "java", "postgresql", "mysql"),
                    4.0),
            new RouteKeywordRule(
                    List.of("文案", "营销", "小红书", "公众号", "抖音", "推广", "种草", "品牌", "内容", "广告"),
                    List.of("marketing", "营销", "内容", "文案", "小红书", "公众号", "抖音", "广告", "品牌"),
                    4.0),
            new RouteKeywordRule(
                    List.of("销售", "客户", "商机", "成交", "线索", "销售支持", "客户管理"),
                    List.of("sales", "销售", "客户", "商机", "成交", "线索"),
                    4.0),
            new RouteKeywordRule(
                    List.of("数据", "报表", "分析", "指标", "看板", "统计", "etl", "excel"),
                    List.of("data", "数据", "报表", "分析", "指标", "看板", "etl", "excel"),
                    3.6),
            new RouteKeywordRule(
                    List.of("测试", "bug", "缺陷", "用例", "质量", "qa", "自动化测试"),
                    List.of("testing", "测试", "bug", "缺陷", "用例", "质量", "qa"),
                    3.8),
            new RouteKeywordRule(
                    List.of("法务", "法律", "合规", "合同", "隐私", "条款"),
                    List.of("legal", "法务", "法律", "合规", "合同", "隐私", "条款"),
                    3.8),
            new RouteKeywordRule(
                    List.of("设计", "ux", "ui", "交互", "视觉", "原型"),
                    List.of("design", "设计", "ux", "ui", "交互", "视觉", "原型"),
                    3.2),
            new RouteKeywordRule(
                    List.of("产品", "需求", "prd", "路线图", "用户故事"),
                    List.of("product", "产品", "需求", "prd", "路线图", "用户故事"),
                    3.2),
            new RouteKeywordRule(
                    List.of("论文", "学术", "研究", "文献", "摘要"),
                    List.of("academic", "学术", "研究", "文献", "摘要", "论文"),
                    3.2));

    private final ObjectMapper objectMapper;
    private final ChatClient.Builder chatClientBuilder;
    private final AgencyAgentChatHistoryService chatHistoryService;

    private List<DepartmentEntry> departments = List.of();
    private List<AgentEntry> agents = List.of();
    private Map<String, AgentEntry> agentById = Map.of();

    @Autowired
    public AgencyAgentService(ObjectMapper objectMapper, ChatClient.Builder chatClientBuilder,
            AgencyAgentChatHistoryService chatHistoryService) {
        this.objectMapper = objectMapper;
        this.chatClientBuilder = chatClientBuilder;
        this.chatHistoryService = chatHistoryService;
    }

    public AgencyAgentService(ObjectMapper objectMapper, ChatClient.Builder chatClientBuilder) {
        this(objectMapper, chatClientBuilder, null);
    }

    @PostConstruct
    public void loadIndex() throws IOException {
        ClassPathResource resource = new ClassPathResource(INDEX_RESOURCE);
        try (InputStream inputStream = resource.getInputStream()) {
            AgencyAgentsIndex index = objectMapper.readValue(inputStream, AgencyAgentsIndex.class);
            departments = Optional.ofNullable(index.getDepartments()).orElse(List.of()).stream()
                    .sorted(Comparator.comparingInt(d -> Optional.ofNullable(d.getOrder()).orElse(Integer.MAX_VALUE)))
                    .toList();
            agents = Optional.ofNullable(index.getAgents()).orElse(List.of()).stream()
                    .sorted(Comparator.comparingInt(a -> Optional.ofNullable(a.getOrder()).orElse(Integer.MAX_VALUE)))
                    .toList();
            agentById = agents.stream()
                    .collect(Collectors.toMap(AgentEntry::getId, a -> a, (a, b) -> a, LinkedHashMap::new));
        }
        log.info("Agency agents loaded: {} agents, {} departments", agents.size(), departments.size());
    }

    public List<AgencyAgentDepartmentVO> getDepartments() {
        return departments.stream()
                .map(this::toDepartmentVO)
                .toList();
    }

    public List<AgencyAgentSummaryVO> listAgents(String departmentId, String keyword) {
        String normalizedDepartmentId = trimToNull(departmentId);
        String normalizedKeyword = trimToNull(keyword);
        String lowerKeyword = normalizedKeyword == null ? null : normalizedKeyword.toLowerCase(Locale.ROOT);

        return agents.stream()
                .filter(agent -> normalizedDepartmentId == null
                        || "all".equalsIgnoreCase(normalizedDepartmentId)
                        || normalizedDepartmentId.equals(agent.getDepartmentId()))
                .filter(agent -> lowerKeyword == null || matchesKeyword(agent, lowerKeyword))
                .map(this::toSummaryVO)
                .toList();
    }

    public AgencyAgentDetailVO getAgentDetail(String agentId) {
        AgentEntry agent = requireAgent(agentId);
        return toDetailVO(agent, readMarkdown(agent));
    }

    public AgencyAgentChatResponseVO chat(String agentId, String message, String historyJson,
            List<MultipartFile> files, String createBy, String sessionId) {
        AgentEntry agent = requireAgent(agentId);
        String userMessage = Optional.ofNullable(message).orElse("").trim();
        AttachmentContext attachmentContext = extractAttachmentContext(files);

        if (!StringUtils.hasText(userMessage) && !StringUtils.hasText(attachmentContext.text())) {
            throw new IllegalArgumentException("请输入问题或上传可解析的文档附件");
        }

        AgencyAgentChatHistoryService.TurnContext turnContext = chatHistoryService.startManualTurn(
                createBy,
                sessionId,
                userMessage,
                attachmentContext.attachments(),
                agent.getId(),
                agent.getName(),
                agent.getDepartmentName());

        try {
            String systemPrompt = buildSystemPrompt(readMarkdown(agent));
            String userPrompt = buildUserPrompt(userMessage, historyJson, attachmentContext.text());
            String content = chatClientBuilder.defaultSystem(systemPrompt)
                    .build()
                    .prompt()
                    .user(userPrompt)
                    .call()
                    .content();

            chatHistoryService.completeTurn(turnContext, content, AgencyAgentChatHistoryService.STATUS_DONE, null);
            return AgencyAgentChatResponseVO.builder()
                    .sessionId(turnContext.getSessionId())
                    .agentId(agent.getId())
                    .agentName(agent.getName())
                    .content(content)
                    .attachments(attachmentContext.attachments())
                    .build();
        } catch (Exception e) {
            chatHistoryService.completeTurn(turnContext, "", AgencyAgentChatHistoryService.STATUS_FAILED,
                    errorMessageOf(e, "Agent 运行失败"));
            if (e instanceof RuntimeException runtimeException) {
                throw runtimeException;
            }
            throw new RuntimeException(e);
        }
    }

    public Flux<AgencyAgentChatStreamEventVO> chatStream(String agentId, String message, String historyJson,
            List<MultipartFile> files, String createBy, String sessionId) {
        AgentEntry agent = requireAgent(agentId);
        String userMessage = Optional.ofNullable(message).orElse("").trim();
        AttachmentContext attachmentContext = extractAttachmentContext(files);

        if (!StringUtils.hasText(userMessage) && !StringUtils.hasText(attachmentContext.text())) {
            throw new IllegalArgumentException("请输入问题或上传可解析的文档附件");
        }

        AgencyAgentChatHistoryService.TurnContext turnContext = chatHistoryService.startManualTurn(
                createBy,
                sessionId,
                userMessage,
                attachmentContext.attachments(),
                agent.getId(),
                agent.getName(),
                agent.getDepartmentName());
        return runAgentStream(agent, userMessage, historyJson, attachmentContext, turnContext);
    }

    public Flux<AgencyAgentChatStreamEventVO> autoChatStream(String message, String historyJson, String lastAgentId,
            List<MultipartFile> files) {
        return autoChatStream(message, historyJson, lastAgentId, null, files, null, null);
    }

    public Flux<AgencyAgentChatStreamEventVO> autoChatStream(String message, String historyJson, String lastAgentId,
            String mentionedAgentId, List<MultipartFile> files, String createBy, String sessionId) {
        String userMessage = Optional.ofNullable(message).orElse("").trim();
        AttachmentContext attachmentContext = extractAttachmentContext(files);

        if (!StringUtils.hasText(userMessage) && !StringUtils.hasText(attachmentContext.text())) {
            throw new IllegalArgumentException("请输入问题或上传可解析的文档附件");
        }

        AgencyAgentChatHistoryService.TurnContext turnContext = chatHistoryService == null
                ? null
                : chatHistoryService.startAutoTurn(
                        createBy,
                        sessionId,
                        userMessage,
                        attachmentContext.attachments());

        String normalizedMentionedAgentId = trimToNull(mentionedAgentId);
        if (normalizedMentionedAgentId != null) {
            try {
                AgentEntry agent = requireAgent(normalizedMentionedAgentId);
                recordAutoRouteAgentSafely(turnContext, agent);
                AgentRouteDecision decision = buildMentionedRouteDecision(agent);
                return Flux.concat(
                        Flux.just(withSessionId(buildRouteMatchedEvent(agent, decision),
                                turnContext == null ? null : turnContext.getSessionId())),
                        Flux.defer(() -> runAgentStream(agent, userMessage, historyJson, attachmentContext, turnContext)));
            } catch (Exception e) {
                log.warn("Agent @ 指定路由失败, mentionedAgentId={}, reason={}", mentionedAgentId, e.getMessage());
                String messageText = StringUtils.hasText(e.getMessage()) ? e.getMessage() : "@ 指定 Agent 失败";
                String failureMessage = "@ 指定 Agent 失败: " + messageText;
                completeTurnSafely(turnContext, "", AgencyAgentChatHistoryService.STATUS_FAILED, failureMessage);
                return Flux.just(AgencyAgentChatStreamEventVO.builder()
                        .sessionId(turnContext == null ? null : turnContext.getSessionId())
                        .type("ERROR")
                        .routeStatus("FAILED")
                        .message(failureMessage)
                        .build());
            }
        }

        if (isWorkbenchHelpQuestion(userMessage, attachmentContext.text())) {
            return completeSingleAutoRouteEvent(turnContext, buildWorkbenchHelpEvent());
        }
        if (isDirectReplyQuestion(userMessage, attachmentContext.text())) {
            return completeSingleAutoRouteEvent(turnContext, buildDirectReplyEvent(userMessage));
        }

        try {
            AgentRouteDecision decision = routeAgent(userMessage, historyJson, attachmentContext.text(), lastAgentId);
            if (ROUTE_STATUS_DIRECT_REPLY.equals(decision.getStatus())) {
                return completeSingleAutoRouteEvent(turnContext, buildDirectReplyEvent(userMessage));
            }
            if (ROUTE_STATUS_WORKBENCH_HELP.equals(decision.getStatus())) {
                return completeSingleAutoRouteEvent(turnContext, buildWorkbenchHelpEvent());
            }
            if (ROUTE_STATUS_NEEDS_CLARIFICATION.equals(decision.getStatus())) {
                return completeSingleAutoRouteEvent(turnContext, buildRouteClarificationEvent(decision));
            }

            AgentEntry agent = requireAgent(decision.getAgentId());
            recordAutoRouteAgentSafely(turnContext, agent);
            return Flux.concat(
                    Flux.just(withSessionId(buildRouteMatchedEvent(agent, decision),
                            turnContext == null ? null : turnContext.getSessionId())),
                    Flux.defer(() -> runAgentStream(agent, userMessage, historyJson, attachmentContext, turnContext)));
        } catch (Exception e) {
            log.error("Agent 自动路由失败", e);
            String messageText = StringUtils.hasText(e.getMessage()) ? e.getMessage() : "自动路由失败";
            String failureMessage = "自动路由失败: " + messageText;
            completeTurnSafely(turnContext, "", AgencyAgentChatHistoryService.STATUS_FAILED, failureMessage);
            return Flux.just(AgencyAgentChatStreamEventVO.builder()
                    .sessionId(turnContext.getSessionId())
                    .type("ERROR")
                    .routeStatus("FAILED")
                    .message(failureMessage)
                    .build());
        }
    }

    private Flux<AgencyAgentChatStreamEventVO> runAgentStream(AgentEntry agent, String message, String historyJson,
            AttachmentContext attachmentContext, AgencyAgentChatHistoryService.TurnContext turnContext) {
        String systemPrompt = buildSystemPrompt(readMarkdown(agent));
        String userPrompt = buildUserPrompt(message, historyJson, attachmentContext.text());
        StringBuilder assistantBuffer = new StringBuilder();
        String currentSessionId = turnContext == null ? null : turnContext.getSessionId();
        Flux<AgencyAgentChatStreamEventVO> modelStream = chatClientBuilder.defaultSystem(systemPrompt)
                .build()
                .prompt()
                .user(userPrompt)
                .stream()
                .content()
                .map(delta -> buildStreamEvent(agent, "DELTA", delta, null, null, currentSessionId))
                .concatWithValues(buildStreamEvent(agent, "DONE", null, null, "完成", currentSessionId))
                .onErrorResume(e -> {
                    log.error("Agent 工作台流式运行失败, id={}", agent.getId(), e);
                    String errorMessage = StringUtils.hasText(e.getMessage()) ? e.getMessage() : "模型流式调用失败";
                    return Flux.just(buildStreamEvent(agent, "ERROR", null, null,
                            "Agent 运行失败: " + errorMessage, currentSessionId));
                });

        return Flux.concat(
                Flux.just(buildStreamEvent(agent, "META", null, attachmentContext.attachments(), null, currentSessionId)),
                modelStream)
                .doOnNext(event -> {
                    if ("DELTA".equals(event.getType()) && event.getContent() != null) {
                        assistantBuffer.append(event.getContent());
                    } else if ("DONE".equals(event.getType())) {
                        completeTurnSafely(turnContext, assistantBuffer.toString(),
                                AgencyAgentChatHistoryService.STATUS_DONE, null);
                    } else if ("ERROR".equals(event.getType())) {
                        completeTurnSafely(turnContext, assistantBuffer.toString(),
                                AgencyAgentChatHistoryService.STATUS_FAILED, event.getMessage());
                    }
                })
                .doOnCancel(() -> completeTurnSafely(turnContext, assistantBuffer.toString(),
                        AgencyAgentChatHistoryService.STATUS_FAILED, "客户端取消连接"));
    }

    private AgencyAgentChatStreamEventVO buildStreamEvent(AgentEntry agent, String type, String content,
            List<AgencyAgentAttachmentVO> attachments, String message, String sessionId) {
        return AgencyAgentChatStreamEventVO.builder()
                .sessionId(sessionId)
                .type(type)
                .agentId(agent.getId())
                .agentName(agent.getName())
                .departmentName(agent.getDepartmentName())
                .emoji(agent.getEmoji())
                .content(content)
                .attachments(attachments)
                .message(message)
                .build();
    }

    private Flux<AgencyAgentChatStreamEventVO> completeSingleAutoRouteEvent(
            AgencyAgentChatHistoryService.TurnContext turnContext,
            AgencyAgentChatStreamEventVO event) {
        AgencyAgentChatStreamEventVO eventWithSession = withSessionId(event,
                turnContext == null ? null : turnContext.getSessionId());
        completeTurnSafely(turnContext, eventWithSession.getContent(),
                AgencyAgentChatHistoryService.STATUS_DONE, null);
        return Flux.just(eventWithSession);
    }

    private AgencyAgentChatStreamEventVO withSessionId(AgencyAgentChatStreamEventVO event, String sessionId) {
        event.setSessionId(sessionId);
        return event;
    }

    private void recordAutoRouteAgentSafely(AgencyAgentChatHistoryService.TurnContext turnContext, AgentEntry agent) {
        if (chatHistoryService == null) {
            return;
        }
        try {
            chatHistoryService.recordAutoRouteAgent(turnContext, agent.getId(), agent.getName(), agent.getDepartmentName());
        } catch (Exception e) {
            log.warn("记录自动路由命中 Agent 失败, sessionId={}", turnContext == null ? null : turnContext.getSessionId(), e);
        }
    }

    private void completeTurnSafely(AgencyAgentChatHistoryService.TurnContext turnContext,
            String assistantMessage, String status, String errorMessage) {
        if (chatHistoryService == null) {
            return;
        }
        try {
            chatHistoryService.completeTurn(turnContext, assistantMessage, status, errorMessage);
        } catch (Exception e) {
            log.warn("更新 Agent 聊天历史失败, sessionId={}", turnContext == null ? null : turnContext.getSessionId(), e);
        }
    }

    private String errorMessageOf(Exception e, String fallback) {
        return StringUtils.hasText(e.getMessage()) ? e.getMessage() : fallback;
    }

    private AgentRouteDecision routeAgent(String message, String historyJson, String attachmentText, String lastAgentId) {
        List<AgentEntry> routeCandidates = shortlistRouteCandidates(message, historyJson, attachmentText, lastAgentId);
        if (routeCandidates.isEmpty()) {
            return buildNoCandidateClarificationDecision();
        }

        String basePrompt = buildRouterUserPrompt(message, historyJson, attachmentText, lastAgentId, routeCandidates);
        return routeAgentWithCaller(basePrompt, routeCandidates, (systemPrompt, userPrompt) -> chatClientBuilder.defaultSystem(systemPrompt)
                .build()
                .prompt()
                .user(userPrompt)
                .call()
                .content());
    }

    AgentRouteDecision routeAgentWithCaller(String basePrompt, RouteModelCaller caller) {
        return routeAgentWithCaller(basePrompt, null, caller);
    }

    AgentRouteDecision routeAgentWithCaller(String basePrompt, List<AgentEntry> allowedAgents, RouteModelCaller caller) {
        BeanOutputConverter<AgentRouteDecision> converter =
                new BeanOutputConverter<>(AgentRouteDecision.class, objectMapper);
        Set<String> allowedAgentIds = allowedAgents == null ? Set.of() : allowedAgents.stream()
                .map(AgentEntry::getId)
                .collect(Collectors.toSet());
        String basePromptWithFormat = appendRouterFormat(basePrompt, converter);
        String repairInstruction = null;
        String lastRaw = null;
        Exception lastError = null;
        long backoffMs = 500;

        for (int attempt = 1; attempt <= ROUTER_MAX_ATTEMPTS; attempt++) {
            String userPrompt = repairInstruction == null
                    ? basePromptWithFormat
                    : buildRouterRepairPrompt(basePromptWithFormat, lastRaw, repairInstruction);
            try {
                lastRaw = caller.call(buildRouterSystemPrompt(), userPrompt);
                return validateRouteDecision(readRouteDecision(converter, lastRaw), allowedAgentIds);
            } catch (RouteDecisionException e) {
                lastError = e;
                repairInstruction = e.getMessage();
                log.warn("Agent 自动路由返回格式不可用，第{}次尝试，原因: {}", attempt, e.getMessage());
            } catch (Exception e) {
                lastError = e;
                if (!isRetryable(e) || attempt >= ROUTER_MAX_ATTEMPTS) {
                    break;
                }
                log.warn("Agent 自动路由模型调用失败，第{}次重试，原因: {}", attempt, e.getMessage());
                sleepBeforeRetry(backoffMs);
                backoffMs = Math.min(backoffMs * 2, 2_000);
            }
        }

        throw new IllegalStateException("模型路由连续失败，请稍后重试或关闭自动路由手动选择 Agent", lastError);
    }

    private String buildRouterSystemPrompt() {
        return "你是 Agent 工作台的自动路由器。Agent 本质是 skill，你需要根据用户输入选择最适合的 skill。\n"
                + "你只能从用户消息里的候选 Agent Catalog 中选择 agentId，不允许编造。\n"
                + "不是所有输入都必须匹配 Agent：清晰任务才输出 status=MATCHED。\n"
                + "当用户意图过于宽泛、候选接近、或最高置信度低于 0.72 时，输出 status=NEEDS_CLARIFICATION。\n"
                + "如果 lastAgentId 与本轮明显连续，优先保持同一个 Agent；如果用户明显换了任务领域，则重新匹配。\n"
                + "只输出一个 JSON 对象，不要 Markdown、不要解释、不要代码块。\n"
                + "status 只能是 MATCHED、NEEDS_CLARIFICATION。\n"
                + "JSON 字段固定为：status, agentId, confidence, reason, clarificationQuestion, candidates。\n"
                + "confidence 使用 0 到 1 的数字。candidates 最多 3 个，每个包含 agentId, confidence, reason。";
    }

    private String buildRouterUserPrompt(String message, String historyJson, String attachmentText, String lastAgentId,
            List<AgentEntry> routeCandidates) {
        String normalizedLastAgentId = trimToNull(lastAgentId);
        AgentEntry lastAgent = normalizedLastAgentId == null ? null : agentById.get(normalizedLastAgentId);
        String history = clip(normalizeHistory(historyJson), MAX_ROUTER_HISTORY_CHARS);
        String clippedAttachmentText = clip(attachmentText, MAX_ROUTER_HISTORY_CHARS);

        StringBuilder prompt = new StringBuilder();
        if (lastAgent != null) {
            prompt.append("【上一轮匹配 Agent】\n")
                    .append(lastAgent.getId()).append(" / ").append(lastAgent.getName())
                    .append(" / ").append(lastAgent.getDepartmentName()).append("\n\n");
        }
        if (StringUtils.hasText(history)) {
            prompt.append("【页面内历史对话】\n").append(history).append("\n\n");
        }
        if (StringUtils.hasText(clippedAttachmentText)) {
            prompt.append("【附件抽取文本摘要】\n").append(clippedAttachmentText).append("\n\n");
        }
        prompt.append("【候选 Agent Catalog】\n").append(buildAgentCatalogForRouter(routeCandidates)).append("\n\n");
        prompt.append("【用户当前输入】\n").append(message == null ? "" : message.trim()).append("\n\n");
        prompt.append("请只在候选 Agent 中判断。任务明确则 MATCHED；任务方向不清或候选难以区分则 NEEDS_CLARIFICATION。");
        return prompt.toString();
    }

    private String appendRouterFormat(String basePrompt, BeanOutputConverter<AgentRouteDecision> converter) {
        return basePrompt + "\n\n【输出格式】\n" + converter.getFormat();
    }

    private String buildRouterRepairPrompt(String basePrompt, String lastRaw, String repairInstruction) {
        return basePrompt + "\n\n"
                + "【上一次输出不可用】\n"
                + Optional.ofNullable(lastRaw).orElse("").trim() + "\n\n"
                + "【需要修正的问题】\n"
                + repairInstruction + "\n\n"
                + "请重新输出一个严格符合 schema 的 JSON 对象。";
    }

    private String buildAgentCatalogForRouter(List<AgentEntry> catalogAgents) {
        return catalogAgents.stream()
                .map(agent -> "- id: " + safeCatalogText(agent.getId())
                        + " | name: " + safeCatalogText(agent.getName())
                        + " | department: " + safeCatalogText(agent.getDepartmentName())
                        + " | description: " + safeCatalogText(agent.getDescription())
                        + " | sourcePath: " + safeCatalogText(agent.getSourcePath())
                        + " | emoji: " + safeCatalogText(agent.getEmoji()))
                .collect(Collectors.joining("\n"));
    }

    private static String safeCatalogText(String value) {
        return Optional.ofNullable(value).orElse("")
                .replace('\n', ' ')
                .replace('\r', ' ')
                .trim();
    }

    static AgentRouteDecision readRouteDecision(ObjectMapper objectMapper, String raw) {
        BeanOutputConverter<AgentRouteDecision> converter =
                new BeanOutputConverter<>(AgentRouteDecision.class, objectMapper);
        return readRouteDecision(converter, raw);
    }

    private static AgentRouteDecision readRouteDecision(BeanOutputConverter<AgentRouteDecision> converter, String raw) {
        try {
            return converter.convert(extractFirstJsonObject(raw));
        } catch (Exception e) {
            throw new RouteDecisionException("路由模型没有输出可解析的 JSON 对象: " + e.getMessage(), e);
        }
    }

    static String extractFirstJsonObject(String raw) {
        if (raw == null) {
            throw new RouteDecisionException("路由模型返回为空");
        }
        String cleaned = raw.replace("```json", "").replace("```", "").trim();
        int start = cleaned.indexOf('{');
        int end = cleaned.lastIndexOf('}');
        if (start == -1 || end == -1 || start > end) {
            throw new RouteDecisionException("路由模型没有返回 JSON 对象");
        }
        return cleaned.substring(start, end + 1);
    }

    AgentRouteDecision validateRouteDecision(AgentRouteDecision decision) {
        return validateRouteDecision(decision, Set.of());
    }

    private AgentRouteDecision validateRouteDecision(AgentRouteDecision decision, Set<String> allowedAgentIds) {
        if (decision == null) {
            throw new RouteDecisionException("路由结果为空");
        }

        String status = trimToNull(decision.getStatus());
        if (status == null) {
            throw new RouteDecisionException("缺少 status 字段");
        }
        status = status.toUpperCase(Locale.ROOT);
        if (!VALID_ROUTE_STATUSES.contains(status)) {
            throw new RouteDecisionException("未知路由状态: " + decision.getStatus());
        }
        decision.setStatus(status);
        decision.setConfidence(normalizeConfidence(decision.getConfidence()));
        normalizeCandidates(decision, allowedAgentIds);

        if (ROUTE_STATUS_WORKBENCH_HELP.equals(status) || ROUTE_STATUS_DIRECT_REPLY.equals(status)) {
            decision.setAgentId(null);
            if (!StringUtils.hasText(decision.getReason())) {
                decision.setReason(ROUTE_STATUS_WORKBENCH_HELP.equals(status)
                        ? "用户询问 Agent 工作台或自动路由能力"
                        : "用户输入为问候、感谢、确认等非任务消息");
            }
            return decision;
        }

        if (ROUTE_STATUS_NEEDS_CLARIFICATION.equals(status)) {
            if (!StringUtils.hasText(decision.getClarificationQuestion())) {
                decision.setClarificationQuestion("我需要再确认一下任务方向，才能为你选择最合适的 Agent。");
            }
            return decision;
        }

        String agentId = trimToNull(decision.getAgentId());
        if (agentId == null || !agentById.containsKey(agentId) || !isAllowedAgent(agentId, allowedAgentIds)) {
            throw new RouteDecisionException("MATCHED 状态下 agentId 不存在或不在 catalog 中: " + decision.getAgentId());
        }
        decision.setAgentId(agentId);

        double confidence = Optional.ofNullable(decision.getConfidence()).orElse(0.0);
        if (confidence < ROUTE_CONFIDENCE_THRESHOLD) {
            return toClarification(decision, "匹配置信度不足，需要用户补充确认。");
        }

        double runnerUp = topAlternativeConfidence(decision);
        if (runnerUp > 0 && confidence - runnerUp < ROUTE_MIN_CONFIDENCE_GAP) {
            return toClarification(decision, "多个 Agent 的匹配度接近，需要用户确认方向。");
        }

        return decision;
    }

    private boolean isAllowedAgent(String agentId, Set<String> allowedAgentIds) {
        return allowedAgentIds == null || allowedAgentIds.isEmpty() || allowedAgentIds.contains(agentId);
    }

    private void normalizeCandidates(AgentRouteDecision decision, Set<String> allowedAgentIds) {
        List<RouteCandidate> candidates = Optional.ofNullable(decision.getCandidates()).orElse(List.of()).stream()
                .filter(Objects::nonNull)
                .filter(candidate -> StringUtils.hasText(candidate.getAgentId()))
                .peek(candidate -> {
                    candidate.setAgentId(candidate.getAgentId().trim());
                    candidate.setConfidence(normalizeConfidence(candidate.getConfidence()));
                })
                .filter(candidate -> agentById.containsKey(candidate.getAgentId()))
                .filter(candidate -> isAllowedAgent(candidate.getAgentId(), allowedAgentIds))
                .limit(3)
                .collect(Collectors.toCollection(ArrayList::new));
        decision.setCandidates(candidates);
    }

    private AgentRouteDecision toClarification(AgentRouteDecision decision, String question) {
        String matchedAgentId = decision.getAgentId();
        if (StringUtils.hasText(matchedAgentId) && agentById.containsKey(matchedAgentId)
                && decision.getCandidates().stream().noneMatch(candidate -> matchedAgentId.equals(candidate.getAgentId()))) {
            RouteCandidate matched = new RouteCandidate();
            matched.setAgentId(matchedAgentId);
            matched.setConfidence(decision.getConfidence());
            matched.setReason(decision.getReason());
            decision.getCandidates().add(0, matched);
        }
        decision.setStatus(ROUTE_STATUS_NEEDS_CLARIFICATION);
        decision.setAgentId(null);
        decision.setClarificationQuestion(question);
        return decision;
    }

    private double topAlternativeConfidence(AgentRouteDecision decision) {
        String agentId = decision.getAgentId();
        return decision.getCandidates().stream()
                .filter(candidate -> !Objects.equals(agentId, candidate.getAgentId()))
                .map(RouteCandidate::getConfidence)
                .filter(Objects::nonNull)
                .max(Double::compareTo)
                .orElse(0.0);
    }

    private static Double normalizeConfidence(Double confidence) {
        if (confidence == null || confidence.isNaN() || confidence.isInfinite()) {
            return 0.0;
        }
        if (confidence > 1.0 && confidence <= 100.0) {
            confidence = confidence / 100.0;
        }
        return Math.max(0.0, Math.min(1.0, confidence));
    }

    List<String> previewRouteCandidateIds(String message, String historyJson, String attachmentText, String lastAgentId) {
        return shortlistRouteCandidates(message, historyJson, attachmentText, lastAgentId).stream()
                .map(AgentEntry::getId)
                .toList();
    }

    private List<AgentEntry> shortlistRouteCandidates(String message, String historyJson, String attachmentText,
            String lastAgentId) {
        if (agents.isEmpty()) {
            return List.of();
        }

        String queryText = String.join("\n",
                Optional.ofNullable(message).orElse(""),
                clip(normalizeHistory(historyJson), MAX_ROUTER_HISTORY_CHARS),
                clip(Optional.ofNullable(attachmentText).orElse(""), MAX_ROUTER_HISTORY_CHARS));
        String normalizedQuery = normalizeRouteSearchText(queryText);
        if (!StringUtils.hasText(normalizedQuery)) {
            return List.of();
        }

        Set<String> queryTerms = extractRouteQueryTerms(normalizedQuery);
        String normalizedLastAgentId = trimToNull(lastAgentId);

        return agents.stream()
                .map(agent -> new ScoredAgent(agent, scoreRouteAgent(agent, normalizedQuery, queryTerms, normalizedLastAgentId)))
                .filter(item -> item.score() >= ROUTE_MIN_PREFILTER_SCORE)
                .sorted(Comparator
                        .comparingDouble(ScoredAgent::score).reversed()
                        .thenComparing(item -> Optional.ofNullable(item.agent().getOrder()).orElse(Integer.MAX_VALUE)))
                .limit(ROUTER_CANDIDATE_LIMIT)
                .map(ScoredAgent::agent)
                .toList();
    }

    private double scoreRouteAgent(AgentEntry agent, String normalizedQuery, Set<String> queryTerms,
            String normalizedLastAgentId) {
        String agentText = normalizeRouteSearchText(String.join(" ",
                Optional.ofNullable(agent.getId()).orElse(""),
                Optional.ofNullable(agent.getName()).orElse(""),
                Optional.ofNullable(agent.getDescription()).orElse(""),
                Optional.ofNullable(agent.getDepartmentName()).orElse(""),
                Optional.ofNullable(agent.getDepartmentEnglishName()).orElse(""),
                Optional.ofNullable(agent.getSourcePath()).orElse("")));

        double score = 0.0;
        String agentName = normalizeRouteSearchText(agent.getName());
        if (StringUtils.hasText(agentName) && normalizedQuery.contains(agentName)) {
            score += 8.0;
        }
        if (StringUtils.hasText(agent.getId()) && normalizedQuery.contains(agent.getId().toLowerCase(Locale.ROOT))) {
            score += 8.0;
        }
        if (Objects.equals(agent.getId(), normalizedLastAgentId)) {
            score += 0.8;
        }

        for (RouteKeywordRule rule : ROUTE_KEYWORD_RULES) {
            if (containsAny(normalizedQuery, rule.triggers()) && containsAny(agentText, rule.agentTerms())) {
                score += rule.weight();
            }
        }

        for (String term : queryTerms) {
            if (agentText.contains(term)) {
                score += isAscii(term) ? 1.6 : 1.2;
            }
        }
        return score;
    }

    private static Set<String> extractRouteQueryTerms(String normalizedQuery) {
        Set<String> terms = ROUTE_KEYWORD_RULES.stream()
                .flatMap(rule -> rule.triggers().stream())
                .map(AgencyAgentService::normalizeRouteSearchText)
                .filter(StringUtils::hasText)
                .filter(normalizedQuery::contains)
                .collect(Collectors.toSet());

        java.util.regex.Matcher matcher = java.util.regex.Pattern.compile("[a-z0-9+#.]{2,}").matcher(normalizedQuery);
        while (matcher.find()) {
            terms.add(matcher.group());
        }
        return terms;
    }

    private static boolean containsAny(String text, List<String> terms) {
        if (!StringUtils.hasText(text)) {
            return false;
        }
        return terms.stream()
                .map(AgencyAgentService::normalizeRouteSearchText)
                .filter(StringUtils::hasText)
                .anyMatch(text::contains);
    }

    private static boolean isAscii(String value) {
        return value != null && value.chars().allMatch(ch -> ch < 128);
    }

    private static String normalizeRouteSearchText(String value) {
        return Optional.ofNullable(value).orElse("")
                .toLowerCase(Locale.ROOT)
                .replaceAll("[\\s\\p{Punct}，。！？、；：：“”‘’（）【】《》「」『』]+", " ")
                .trim();
    }

    private AgentRouteDecision buildNoCandidateClarificationDecision() {
        AgentRouteDecision decision = new AgentRouteDecision();
        decision.setStatus(ROUTE_STATUS_NEEDS_CLARIFICATION);
        decision.setConfidence(0.0);
        decision.setClarificationQuestion("请再补充一下你要完成的任务类型，例如前端页面、后端接口、营销文案、数据分析或销售支持。");
        decision.setCandidates(List.of());
        return decision;
    }

    static boolean isWorkbenchHelpQuestion(String message, String attachmentText) {
        if (!StringUtils.hasText(message) || StringUtils.hasText(attachmentText)) {
            return false;
        }

        String normalized = normalizeWorkbenchHelpText(message);
        if (!StringUtils.hasText(normalized)) {
            return false;
        }
        if (WORKBENCH_HELP_EXACT_MESSAGES.contains(normalized)) {
            return true;
        }
        if (looksLikeUserTask(normalized)) {
            return false;
        }
        return WORKBENCH_HELP_MESSAGE_FRAGMENTS.stream().anyMatch(normalized::contains);
    }

    static boolean isDirectReplyQuestion(String message, String attachmentText) {
        if (!StringUtils.hasText(message) || StringUtils.hasText(attachmentText)) {
            return false;
        }

        String normalized = normalizeWorkbenchHelpText(message);
        if (!StringUtils.hasText(normalized) || looksLikeUserTask(normalized)) {
            return false;
        }
        if (DIRECT_REPLY_EXACT_MESSAGES.contains(normalized)) {
            return true;
        }
        return normalized.length() <= 12
                && DIRECT_REPLY_MESSAGE_FRAGMENTS.stream().anyMatch(normalized::contains);
    }

    private static boolean looksLikeUserTask(String normalized) {
        return WORKBENCH_HELP_TASK_MARKERS.stream().anyMatch(normalized::contains);
    }

    private static String normalizeWorkbenchHelpText(String message) {
        return Optional.ofNullable(message).orElse("")
                .toLowerCase(Locale.ROOT)
                .replaceAll("[\\s\\p{Punct}，。！？、；：：“”‘’（）【】《》「」『』]+", "")
                .trim();
    }

    private AgencyAgentChatStreamEventVO buildDirectReplyEvent(String message) {
        String normalized = normalizeWorkbenchHelpText(message);
        String content;
        if (Set.of("谢谢", "感谢", "多谢", "辛苦了", "thankyou", "thanks", "thx").contains(normalized)) {
            content = "不客气。你可以继续描述要做的任务，我会自动匹配合适的 Agent。";
        } else if (Set.of("再见", "拜拜", "bye", "goodbye").contains(normalized)) {
            content = "好的，随时回来继续。";
        } else if (Set.of("好的", "好", "ok", "okay", "收到", "明白", "嗯").contains(normalized)) {
            content = "收到。你可以继续补充任务目标，我会帮你选择合适的 Agent。";
        } else {
            content = "你好！请直接描述你想完成的任务，比如做页面、写文案、分析数据或检查代码，我会自动选择合适的 Agent。";
        }

        return AgencyAgentChatStreamEventVO.builder()
                .type("ROUTE")
                .routeStatus(ROUTE_STATUS_DIRECT_REPLY)
                .content(content)
                .message("直接回复")
                .reason("用户输入为问候、感谢、确认等非任务消息")
                .requiresConfirmation(false)
                .candidates(List.of())
                .build();
    }

    private AgencyAgentChatStreamEventVO buildWorkbenchHelpEvent() {
        return AgencyAgentChatStreamEventVO.builder()
                .type("ROUTE")
                .routeStatus(ROUTE_STATUS_WORKBENCH_HELP)
                .content("""
                        我可以根据你的任务自动选择合适的 Agent。你可以直接说：
                        - 帮我做一个 Vue 登录页
                        - 帮我设计数据库表
                        - 帮我写一份营销文案
                        - 帮我检查这段代码的问题

                        如果任务不够明确，我会先追问；如果匹配明确，我会告诉你已匹配到哪个 Agent 并开始处理。
                        """.trim())
                .message("工作台帮助")
                .reason("用户询问 Agent 工作台或自动路由能力")
                .requiresConfirmation(false)
                .candidates(List.of())
                .build();
    }

    private AgentRouteDecision buildMentionedRouteDecision(AgentEntry agent) {
        AgentRouteDecision decision = new AgentRouteDecision();
        decision.setStatus(ROUTE_STATUS_MATCHED);
        decision.setAgentId(agent.getId());
        decision.setConfidence(1.0);
        decision.setReason("用户通过 @ 指定 Agent");
        decision.setCandidates(List.of());
        return decision;
    }

    private AgencyAgentChatStreamEventVO buildRouteMatchedEvent(AgentEntry agent, AgentRouteDecision decision) {
        String reason = trimToNull(decision.getReason());
        String content = "我已经为您匹配到「" + agent.getName() + "」";
        if (reason != null) {
            content += "：" + reason;
        }
        content += "\n\n正在交给该 Agent 处理。";

        return AgencyAgentChatStreamEventVO.builder()
                .type("ROUTE")
                .routeStatus(ROUTE_STATUS_MATCHED)
                .agentId(agent.getId())
                .agentName(agent.getName())
                .departmentName(agent.getDepartmentName())
                .emoji(agent.getEmoji())
                .content(content)
                .message("匹配完成")
                .confidence(decision.getConfidence())
                .reason(reason)
                .requiresConfirmation(false)
                .candidates(toCandidateVOs(decision.getCandidates()))
                .build();
    }

    private AgencyAgentChatStreamEventVO buildRouteClarificationEvent(AgentRouteDecision decision) {
        List<AgencyAgentRouteCandidateVO> candidates = toCandidateVOs(decision.getCandidates());
        StringBuilder content = new StringBuilder("我需要再确认一下再选择 Agent：\n")
                .append(decision.getClarificationQuestion());
        if (!candidates.isEmpty()) {
            content.append("\n\n候选 Agent：");
            for (AgencyAgentRouteCandidateVO candidate : candidates) {
                content.append("\n- 「").append(candidate.getAgentName()).append("」");
                if (candidate.getConfidence() != null) {
                    content.append("（置信度 ").append(String.format(Locale.ROOT, "%.2f", candidate.getConfidence())).append("）");
                }
                if (StringUtils.hasText(candidate.getReason())) {
                    content.append("：").append(candidate.getReason());
                }
            }
        }

        return AgencyAgentChatStreamEventVO.builder()
                .type("ROUTE")
                .routeStatus(ROUTE_STATUS_NEEDS_CLARIFICATION)
                .content(content.toString())
                .message("需要补充确认")
                .confidence(decision.getConfidence())
                .clarificationQuestion(decision.getClarificationQuestion())
                .requiresConfirmation(true)
                .candidates(candidates)
                .build();
    }

    private List<AgencyAgentRouteCandidateVO> toCandidateVOs(List<RouteCandidate> candidates) {
        return Optional.ofNullable(candidates).orElse(List.of()).stream()
                .map(candidate -> {
                    AgentEntry agent = agentById.get(candidate.getAgentId());
                    if (agent == null) {
                        return null;
                    }
                    return AgencyAgentRouteCandidateVO.builder()
                            .agentId(agent.getId())
                            .agentName(agent.getName())
                            .departmentName(agent.getDepartmentName())
                            .emoji(agent.getEmoji())
                            .confidence(candidate.getConfidence())
                            .reason(candidate.getReason())
                            .build();
                })
                .filter(Objects::nonNull)
                .toList();
    }

    private static void sleepBeforeRetry(long backoffMs) {
        try {
            Thread.sleep(backoffMs);
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
            throw new RuntimeException("重试被中断", ie);
        }
    }

    private boolean isRetryable(Throwable ex) {
        Throwable cur = ex;
        while (cur != null) {
            if (cur instanceof SocketException || cur instanceof IOException || cur instanceof UncheckedIOException
                    || cur instanceof ResourceAccessException) {
                return true;
            }
            if (cur instanceof HttpStatusCodeException statusException) {
                int statusCode = statusException.getStatusCode().value();
                return statusCode == 429 || statusCode >= 500;
            }
            cur = cur.getCause();
        }
        return false;
    }

    private String buildSystemPrompt(String markdown) {
        return markdown + "\n\n"
                + "你正在本系统的 Agent 工作台中运行。请严格遵循上面的角色设定、流程和交付物要求。"
                + "默认使用中文回复；如果用户明确要求其他语言，则按用户要求执行。"
                + "如果附件上下文不足以支撑结论，请直接说明缺失的信息。";
    }

    private String buildUserPrompt(String message, String historyJson, String attachmentText) {
        StringBuilder prompt = new StringBuilder();
        String history = normalizeHistory(historyJson);
        if (StringUtils.hasText(history)) {
            prompt.append("【本轮页面内历史对话】\n").append(history).append("\n\n");
        }
        if (StringUtils.hasText(attachmentText)) {
            prompt.append("【用户上传附件抽取文本】\n").append(attachmentText).append("\n\n");
        }
        prompt.append("【用户当前输入】\n").append(message == null ? "" : message.trim());
        return prompt.toString();
    }

    private AttachmentContext extractAttachmentContext(List<MultipartFile> files) {
        if (files == null || files.isEmpty()) {
            return new AttachmentContext("", List.of());
        }

        List<AgencyAgentAttachmentVO> attachments = new ArrayList<>();
        StringBuilder context = new StringBuilder();
        int totalChars = 0;

        for (MultipartFile file : files) {
            if (file == null || file.isEmpty()) {
                continue;
            }

            String fileName = Optional.ofNullable(file.getOriginalFilename()).filter(StringUtils::hasText).orElse("attachment");
            if (isImageFile(fileName, file.getContentType())) {
                attachments.add(AgencyAgentAttachmentVO.builder()
                        .fileName(fileName)
                        .status("SKIPPED")
                        .charCount(0)
                        .message("图片附件暂不进入模型分析")
                        .build());
                continue;
            }

            try {
                String text = normalizeAttachmentText(extractText(file));
                if (!StringUtils.hasText(text)) {
                    attachments.add(AgencyAgentAttachmentVO.builder()
                            .fileName(fileName)
                            .status("EMPTY")
                            .charCount(0)
                            .message("未解析出可用文本")
                            .build());
                    continue;
                }

                int remaining = MAX_ATTACHMENT_CHARS_TOTAL - totalChars;
                if (remaining <= 0) {
                    attachments.add(AgencyAgentAttachmentVO.builder()
                            .fileName(fileName)
                            .status("SKIPPED")
                            .charCount(text.length())
                            .message("本轮附件内容已达上限，未继续加入分析")
                            .build());
                    continue;
                }

                AttachmentTextClip clip = clipAttachmentText(text, remaining);

                context.append("### ").append(fileName).append("\n").append(clip.content()).append("\n\n");
                totalChars += clip.content().length();
                attachments.add(AgencyAgentAttachmentVO.builder()
                        .fileName(fileName)
                        .status("OK")
                        .charCount(text.length())
                        .message(clip.truncated() ? "内容较长，已截取部分文本用于本次分析" : "已用于本次分析")
                        .build());
            } catch (Exception e) {
                log.warn("附件解析失败: {}", fileName, e);
                attachments.add(AgencyAgentAttachmentVO.builder()
                        .fileName(fileName)
                        .status("FAILED")
                        .charCount(0)
                        .message("附件解析失败: " + e.getMessage())
                        .build());
            }
        }

        return new AttachmentContext(context.toString().trim(), attachments);
    }

    private String extractText(MultipartFile file) throws IOException {
        byte[] bytes = file.getBytes();
        ByteArrayResource resource = new ByteArrayResource(bytes) {
            @Override
            public String getFilename() {
                return file.getOriginalFilename();
            }
        };
        TikaDocumentReader reader = new TikaDocumentReader(resource);
        List<Document> documents = reader.get();
        if (documents == null || documents.isEmpty()) {
            return "";
        }
        return documents.stream()
                .map(Document::getText)
                .filter(Objects::nonNull)
                .filter(StringUtils::hasText)
                .collect(Collectors.joining("\n\n"));
    }

    private String normalizeHistory(String historyJson) {
        if (!StringUtils.hasText(historyJson)) {
            return "";
        }
        try {
            List<ChatHistoryMessage> history = objectMapper.readValue(historyJson, new TypeReference<>() {});
            String joined = history.stream()
                    .filter(item -> StringUtils.hasText(item.getContent()))
                    .map(item -> {
                        String role = "assistant".equalsIgnoreCase(item.getRole()) ? "助手" : "用户";
                        return role + "：" + item.getContent().trim();
                    })
                    .collect(Collectors.joining("\n\n"));
            return clip(joined, MAX_HISTORY_CHARS);
        } catch (Exception e) {
            return clip(historyJson, MAX_HISTORY_CHARS);
        }
    }

    private boolean matchesKeyword(AgentEntry agent, String lowerKeyword) {
        return contains(agent.getId(), lowerKeyword)
                || contains(agent.getName(), lowerKeyword)
                || contains(agent.getDescription(), lowerKeyword)
                || contains(agent.getDepartmentName(), lowerKeyword)
                || contains(agent.getDepartmentEnglishName(), lowerKeyword)
                || contains(agent.getSourcePath(), lowerKeyword);
    }

    private boolean contains(String value, String lowerKeyword) {
        return value != null && value.toLowerCase(Locale.ROOT).contains(lowerKeyword);
    }

    private AgentEntry requireAgent(String agentId) {
        String id = trimToNull(agentId);
        if (id == null || !agentById.containsKey(id)) {
            throw new IllegalArgumentException("Agent 不存在: " + agentId);
        }
        return agentById.get(id);
    }

    private String readMarkdown(AgentEntry agent) {
        try {
            ClassPathResource resource = new ClassPathResource("agency-agents/" + agent.getMarkdownPath());
            try (InputStream inputStream = resource.getInputStream()) {
                return new String(inputStream.readAllBytes(), StandardCharsets.UTF_8);
            }
        } catch (IOException e) {
            throw new IllegalStateException("读取 Agent Markdown 失败: " + agent.getId(), e);
        }
    }

    private AgencyAgentDepartmentVO toDepartmentVO(DepartmentEntry entry) {
        return AgencyAgentDepartmentVO.builder()
                .id(entry.getId())
                .name(entry.getName())
                .englishName(entry.getEnglishName())
                .agentCount(entry.getAgentCount())
                .order(entry.getOrder())
                .build();
    }

    private AgencyAgentSummaryVO toSummaryVO(AgentEntry entry) {
        return AgencyAgentSummaryVO.builder()
                .id(entry.getId())
                .name(entry.getName())
                .description(entry.getDescription())
                .departmentId(entry.getDepartmentId())
                .departmentName(entry.getDepartmentName())
                .departmentEnglishName(entry.getDepartmentEnglishName())
                .sourceType(entry.getSourceType())
                .emoji(entry.getEmoji())
                .color(entry.getColor())
                .sourcePath(entry.getSourcePath())
                .order(entry.getOrder())
                .build();
    }

    private AgencyAgentDetailVO toDetailVO(AgentEntry entry, String markdown) {
        return AgencyAgentDetailVO.builder()
                .id(entry.getId())
                .name(entry.getName())
                .description(entry.getDescription())
                .departmentId(entry.getDepartmentId())
                .departmentName(entry.getDepartmentName())
                .departmentEnglishName(entry.getDepartmentEnglishName())
                .sourceType(entry.getSourceType())
                .emoji(entry.getEmoji())
                .color(entry.getColor())
                .sourcePath(entry.getSourcePath())
                .order(entry.getOrder())
                .markdown(markdown)
                .build();
    }

    private static String trimToNull(String value) {
        if (!StringUtils.hasText(value)) {
            return null;
        }
        return value.trim();
    }

    private static String clip(String value, int maxChars) {
        if (value == null || value.length() <= maxChars) {
            return value == null ? "" : value;
        }
        return value.substring(0, maxChars) + "\n\n[内容过长，已截断]";
    }

    static String normalizeAttachmentText(String value) {
        if (value == null) {
            return "";
        }
        return value
                .replace("\r\n", "\n")
                .replace('\r', '\n')
                .replace('\u00A0', ' ')
                .replaceAll("[\\u200B-\\u200D\\uFEFF]", "")
                .replaceAll("[ \\t\\x0B\\f]*\\n[ \\t\\x0B\\f]*", "\n")
                .replaceAll("\\n{3,}", "\n\n")
                .trim();
    }

    static AttachmentTextClip clipAttachmentText(String value, int remainingChars) {
        String text = value == null ? "" : value;
        int maxChars = Math.max(0, Math.min(MAX_ATTACHMENT_CHARS_PER_FILE, remainingChars));
        if (text.length() <= maxChars) {
            return new AttachmentTextClip(text, false);
        }
        int textLimit = Math.max(0, maxChars - ATTACHMENT_TRUNCATED_MARKER.length());
        String clipped = textLimit > 0
                ? text.substring(0, textLimit).stripTrailing() + ATTACHMENT_TRUNCATED_MARKER
                : text.substring(0, maxChars).stripTrailing();
        return new AttachmentTextClip(clipped, true);
    }

    record AttachmentTextClip(String content, boolean truncated) {
    }

    private static boolean isImageFile(String fileName, String contentType) {
        String lowerName = Optional.ofNullable(fileName).orElse("").toLowerCase(Locale.ROOT);
        String lowerType = Optional.ofNullable(contentType).orElse("").toLowerCase(Locale.ROOT);
        return lowerType.startsWith("image/")
                || lowerName.endsWith(".png")
                || lowerName.endsWith(".jpg")
                || lowerName.endsWith(".jpeg")
                || lowerName.endsWith(".gif")
                || lowerName.endsWith(".webp")
                || lowerName.endsWith(".bmp");
    }

    private record RouteKeywordRule(List<String> triggers, List<String> agentTerms, double weight) {
    }

    private record ScoredAgent(AgentEntry agent, double score) {
    }

    private record AttachmentContext(String text, List<AgencyAgentAttachmentVO> attachments) {
    }

    @Data
    @NoArgsConstructor
    @JsonIgnoreProperties(ignoreUnknown = true)
    private static class AgencyAgentsIndex {
        private Integer agentCount;
        private Integer departmentCount;
        private List<DepartmentEntry> departments;
        private List<AgentEntry> agents;
    }

    @Data
    @NoArgsConstructor
    @JsonIgnoreProperties(ignoreUnknown = true)
    private static class DepartmentEntry {
        private String id;
        private String name;
        private String englishName;
        private Integer agentCount;
        private Integer order;
    }

    @Data
    @NoArgsConstructor
    @JsonIgnoreProperties(ignoreUnknown = true)
    private static class AgentEntry {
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
        private String markdownPath;
        private Integer order;
    }

    @Data
    @NoArgsConstructor
    @JsonIgnoreProperties(ignoreUnknown = true)
    static class AgentRouteDecision {
        private String status;
        private String agentId;
        private Double confidence;
        private String reason;
        private String clarificationQuestion;
        private List<RouteCandidate> candidates = List.of();
    }

    @Data
    @NoArgsConstructor
    @JsonIgnoreProperties(ignoreUnknown = true)
    static class RouteCandidate {
        private String agentId;
        private Double confidence;
        private String reason;
    }

    static class RouteDecisionException extends RuntimeException {
        RouteDecisionException(String message) {
            super(message);
        }

        RouteDecisionException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    @FunctionalInterface
    interface RouteModelCaller {
        String call(String systemPrompt, String userPrompt);
    }

    @Data
    @NoArgsConstructor
    @JsonIgnoreProperties(ignoreUnknown = true)
    private static class ChatHistoryMessage {
        private String role;
        private String content;
    }
}
