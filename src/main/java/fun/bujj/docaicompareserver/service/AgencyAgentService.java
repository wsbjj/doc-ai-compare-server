package fun.bujj.docaicompareserver.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import fun.bujj.docaicompareserver.model.vo.AgencyAgentAttachmentVO;
import fun.bujj.docaicompareserver.model.vo.AgencyAgentChatResponseVO;
import fun.bujj.docaicompareserver.model.vo.AgencyAgentChatStreamEventVO;
import fun.bujj.docaicompareserver.model.vo.AgencyAgentDepartmentVO;
import fun.bujj.docaicompareserver.model.vo.AgencyAgentDetailVO;
import fun.bujj.docaicompareserver.model.vo.AgencyAgentSummaryVO;
import jakarta.annotation.PostConstruct;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.document.Document;
import org.springframework.ai.reader.tika.TikaDocumentReader;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;
import reactor.core.publisher.Flux;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * Agent 工作台内置角色库服务。
 *
 * <p>角色资产来自 agency-agents-zh 的静态快照，随后端一起发布，不依赖运行时网络。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AgencyAgentService {

    private static final String INDEX_RESOURCE = "agency-agents/index.json";
    private static final int MAX_ATTACHMENT_CHARS_PER_FILE = 8_000;
    private static final int MAX_ATTACHMENT_CHARS_TOTAL = 20_000;
    private static final int MAX_HISTORY_CHARS = 6_000;
    private static final String ATTACHMENT_TRUNCATED_MARKER = "\n\n[附件内容过长，已截取部分文本]";

    private final ObjectMapper objectMapper;
    private final ChatClient.Builder chatClientBuilder;

    private List<DepartmentEntry> departments = List.of();
    private List<AgentEntry> agents = List.of();
    private Map<String, AgentEntry> agentById = Map.of();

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

    public AgencyAgentChatResponseVO chat(String agentId, String message, String historyJson, List<MultipartFile> files) {
        AgentEntry agent = requireAgent(agentId);
        String userMessage = Optional.ofNullable(message).orElse("").trim();
        AttachmentContext attachmentContext = extractAttachmentContext(files);

        if (!StringUtils.hasText(userMessage) && !StringUtils.hasText(attachmentContext.text())) {
            throw new IllegalArgumentException("请输入问题或上传可解析的文档附件");
        }

        String systemPrompt = buildSystemPrompt(readMarkdown(agent));
        String userPrompt = buildUserPrompt(userMessage, historyJson, attachmentContext.text());
        String content = chatClientBuilder.defaultSystem(systemPrompt)
                .build()
                .prompt()
                .user(userPrompt)
                .call()
                .content();

        return AgencyAgentChatResponseVO.builder()
                .agentId(agent.getId())
                .agentName(agent.getName())
                .content(content)
                .attachments(attachmentContext.attachments())
                .build();
    }

    public Flux<AgencyAgentChatStreamEventVO> chatStream(String agentId, String message, String historyJson,
            List<MultipartFile> files) {
        AgentEntry agent = requireAgent(agentId);
        String userMessage = Optional.ofNullable(message).orElse("").trim();
        AttachmentContext attachmentContext = extractAttachmentContext(files);

        if (!StringUtils.hasText(userMessage) && !StringUtils.hasText(attachmentContext.text())) {
            throw new IllegalArgumentException("请输入问题或上传可解析的文档附件");
        }

        String systemPrompt = buildSystemPrompt(readMarkdown(agent));
        String userPrompt = buildUserPrompt(userMessage, historyJson, attachmentContext.text());
        Flux<AgencyAgentChatStreamEventVO> modelStream = chatClientBuilder.defaultSystem(systemPrompt)
                .build()
                .prompt()
                .user(userPrompt)
                .stream()
                .content()
                .map(delta -> buildStreamEvent(agent, "DELTA", delta, null, null))
                .concatWithValues(buildStreamEvent(agent, "DONE", null, null, "完成"))
                .onErrorResume(e -> {
                    log.error("Agent 工作台流式运行失败, id={}", agent.getId(), e);
                    String errorMessage = StringUtils.hasText(e.getMessage()) ? e.getMessage() : "模型流式调用失败";
                    return Flux.just(buildStreamEvent(agent, "ERROR", null, null, "Agent 运行失败: " + errorMessage));
                });

        return Flux.concat(
                Flux.just(buildStreamEvent(agent, "META", null, attachmentContext.attachments(), null)),
                modelStream);
    }

    private AgencyAgentChatStreamEventVO buildStreamEvent(AgentEntry agent, String type, String content,
            List<AgencyAgentAttachmentVO> attachments, String message) {
        return AgencyAgentChatStreamEventVO.builder()
                .type(type)
                .agentId(agent.getId())
                .agentName(agent.getName())
                .content(content)
                .attachments(attachments)
                .message(message)
                .build();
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
    private static class ChatHistoryMessage {
        private String role;
        private String content;
    }
}
