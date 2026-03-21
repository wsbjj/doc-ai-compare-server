package fun.bujj.docaicompareserver.service.ai.rag;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;

import java.util.Base64;
import java.util.List;
import java.util.Map;

/**
 * OCR 服务：调用 OpenAI 兼容的视觉对话接口识别图片中的文字。
 *
 * <p>
 * 无需安装 Tesseract 等本地 OCR；由 PDFBox 将页面/插图渲染为 PNG，再调用网关上的多模态模型。
 *
 * <p>
 * 请求 URL 默认由 {@code spring.ai.openai.base-url} 规范化拼接为 {@code .../v1/chat/completions}，
 * 避免漏写 {@code /v1} 时网关返回 HTML 导致 “no suitable HttpMessageConverter … text/html”。
 */
@Slf4j
@Service
public class OcrService {

    private final RestClient.Builder restClientBuilder;
    private final ObjectMapper objectMapper;

    @Value("${spring.ai.openai.api-key}")
    private String apiKey;

    @Value("${spring.ai.openai.base-url}")
    private String baseUrl;

    @Value("${ocr.model:Qwen/Qwen2.5-VL-7B-Instruct}")
    private String ocrModel;

    @Value("${ocr.enabled:true}")
    private boolean ocrEnabled;

    /**
     * 完整 Chat Completions URL；留空则根据 base-url 自动拼 {@code /v1/chat/completions}
     */
    @Value("${ocr.chat-completions-url:}")
    private String chatCompletionsUrlOverride;

    private static final String OCR_PROMPT_PREFIX = "\u8bf7\u8bc6\u522b\u56fe\u7247\u4e2d\u6240\u6709\u53ef\u89c1\u7684\u6587\u5b57\u5185\u5bb9\uff0c\u5305\u62ec\u8868\u683c\u3001\u56fe\u8868\u6807\u6ce8\u3001\u6c34\u5370\u7b49\u3002"
            +
            "\u53ea\u8f93\u51fa\u8bc6\u522b\u5230\u7684\u6587\u5b57\uff0c\u4e0d\u8981\u6dfb\u52a0\u4efb\u4f55\u89e3\u91ca\u6216\u63cf\u8ff0\u3002\u5982\u679c\u56fe\u7247\u4e2d\u6ca1\u6709\u6587\u5b57\uff0c\u8f93\u51fa\u300c\u65e0\u6587\u5b57\u5185\u5bb9\u300d\u3002";

    public OcrService(RestClient.Builder restClientBuilder, ObjectMapper objectMapper) {
        this.restClientBuilder = restClientBuilder;
        this.objectMapper = objectMapper;
    }

    /**
     * 对图片字节数组进行 OCR 识别
     *
     * @param imageBytes 图片字节数组（支持 PNG、JPEG、WEBP 等）
     * @param imageType  图片 MIME 类型，如 "image/png"、"image/jpeg"
     * @param hint       图片上下文提示（如所在页码、图片描述），用于生成语义标记
     * @return 包含语义标记的 OCR 结果，格式：{@code [图片识别数据: ...]}；
     *         识别失败或未启用时返回空字符串
     */
    public String recognizeImage(byte[] imageBytes, String imageType, String hint) {
        if (!ocrEnabled)
            return "";
        if (imageBytes == null || imageBytes.length == 0)
            return "";

        try {
            String base64Image = Base64.getEncoder().encodeToString(imageBytes);
            String dataUrl = "data:" + imageType + ";base64," + base64Image;

            Map<String, Object> requestBody = Map.of(
                    "model", ocrModel,
                    "max_tokens", 2048,
                    "messages", List.of(
                            Map.of(
                                    "role", "user",
                                    "content", List.of(
                                            Map.of("type", "image_url",
                                                    "image_url", Map.of("url", dataUrl)),
                                            Map.of("type", "text",
                                                    "text", OCR_PROMPT_PREFIX)))));

            RestClient client = restClientBuilder
                    .defaultHeader("Authorization", "Bearer " + apiKey)
                    .defaultHeader("Accept", "application/json")
                    .build();

            String url = resolveChatCompletionsUrl();
            String jsonBody = objectMapper.writeValueAsString(requestBody);

            String raw = client.post()
                    .uri(url)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(jsonBody)
                    .retrieve()
                    .body(String.class);

            if (raw == null || raw.isBlank()) {
                log.warn("OCR 接口返回空 body，url={}", url);
                return "";
            }

            if (looksLikeHtml(raw)) {
                log.warn("OCR 接口返回 HTML（多为网关/404/鉴权页），请检查 ocr.chat-completions-url 与 spring.ai.openai.base-url。url={}, 片段={}",
                        url, abbreviate(raw, 240));
                return "";
            }

            Map<String, Object> response = objectMapper.readValue(raw, new TypeReference<>() {
            });
            String ocrText = extractContent(response);

            if (ocrText == null || ocrText.isBlank() || ocrText.contains("无文字内容")) {
                return "";
            }

            String label = (hint != null && !hint.isBlank()) ? hint : "图片";
            return "\n[图片识别数据: " + label + " — " + ocrText.strip() + "]\n";

        } catch (JsonProcessingException e) {
            log.warn("OCR 响应非 JSON（已降级）: {}", e.getMessage());
            return "";
        } catch (Exception e) {
            log.warn("OCR 识别失败（已降级，不影响主流程）: {}", e.getMessage());
            return "";
        }
    }

    private String resolveChatCompletionsUrl() {
        if (StringUtils.hasText(chatCompletionsUrlOverride)) {
            return chatCompletionsUrlOverride.trim();
        }
        String root = baseUrl.trim();
        while (root.endsWith("/")) {
            root = root.substring(0, root.length() - 1);
        }
        if (root.endsWith("/v1")) {
            return root + "/chat/completions";
        }
        return root + "/v1/chat/completions";
    }

    private static boolean looksLikeHtml(String raw) {
        String s = raw.strip();
        return s.startsWith("<!") || s.startsWith("<html") || s.startsWith("<HTML")
                || (s.startsWith("<") && s.regionMatches(true, 0, "<head", 0, 5));
    }

    private static String abbreviate(String s, int max) {
        String t = s.replaceAll("\\s+", " ").trim();
        return t.length() <= max ? t : t.substring(0, max) + "…";
    }

    @SuppressWarnings({ "unchecked", "rawtypes" })
    private String extractContent(Map<String, Object> response) {
        if (response == null)
            return null;
        Object choices = response.get("choices");
        if (!(choices instanceof List<?> list) || list.isEmpty())
            return null;
        Object first = list.get(0);
        if (!(first instanceof Map<?, ?> choiceMap))
            return null;
        Object message = choiceMap.get("message");
        if (!(message instanceof Map<?, ?> msgMap))
            return null;
        Object content = msgMap.get("content");
        return content instanceof String s ? s : null;
    }
}
