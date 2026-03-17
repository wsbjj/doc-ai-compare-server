package fun.bujj.docaicompareserver.service.ai.rag;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.util.Base64;
import java.util.List;
import java.util.Map;

/**
 * OCR 服务：调用视觉大模型识别图片中的文字
 *
 * <p>
 * 使用 SiliconFlow 的 OpenAI-compatible Vision API，
 * 模型：{@code Qwen/Qwen2.5-VL-7B-Instruct}（支持中英文 OCR）。
 *
 * <p>
 * 识别结果会被包裹在语义标记中：
 * 
 * <pre>{@code [图片识别数据: 识别出的文字内容]}</pre>
 * 
 * 这样 LLM 在阅读上下文时能区分"正文"和"图片来源的信息"。
 *
 * <p>
 * 任何异常都会静默降级，返回空字符串，不影响主流程。
 */
@Slf4j
@Service
public class OcrService {

    @Value("${spring.ai.openai.api-key}")
    private String apiKey;

    @Value("${spring.ai.openai.base-url}")
    private String baseUrl;

    @Value("${ocr.model:Qwen/Qwen2.5-VL-7B-Instruct}")
    private String ocrModel;

    @Value("${ocr.enabled:true}")
    private boolean ocrEnabled;

    private static final String OCR_PROMPT_PREFIX = "\u8bf7\u8bc6\u522b\u56fe\u7247\u4e2d\u6240\u6709\u53ef\u89c1\u7684\u6587\u5b57\u5185\u5bb9\uff0c\u5305\u62ec\u8868\u683c\u3001\u56fe\u8868\u6807\u6ce8\u3001\u6c34\u5370\u7b49\u3002"
            +
            "\u53ea\u8f93\u51fa\u8bc6\u522b\u5230\u7684\u6587\u5b57\uff0c\u4e0d\u8981\u6dfb\u52a0\u4efb\u4f55\u89e3\u91ca\u6216\u63cf\u8ff0\u3002\u5982\u679c\u56fe\u7247\u4e2d\u6ca1\u6709\u6587\u5b57\uff0c\u8f93\u51fa\u300c\u65e0\u6587\u5b57\u5185\u5bb9\u300d\u3002";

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

            // 构建 OpenAI-compatible vision 请求体
            Map<String, Object> requestBody = Map.of(
                    "model", ocrModel,
                    "max_tokens", 1024,
                    "messages", List.of(
                            Map.of(
                                    "role", "user",
                                    "content", List.of(
                                            Map.of("type", "image_url",
                                                    "image_url", Map.of("url", dataUrl)),
                                            Map.of("type", "text",
                                                    "text", OCR_PROMPT_PREFIX)))));

            RestClient restClient = RestClient.builder()
                    .defaultHeader("Authorization", "Bearer " + apiKey)
                    .build();

            String chatUrl = baseUrl + "/chat/completions";

            @SuppressWarnings("unchecked")
            Map<String, Object> response = restClient.post()
                    .uri(chatUrl)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(requestBody)
                    .retrieve()
                    .body(Map.class);

            String ocrText = extractContent(response);

            if (ocrText == null || ocrText.isBlank() || ocrText.contains("无文字内容")) {
                return "";
            }

            // 包裹语义标记
            String label = (hint != null && !hint.isBlank()) ? hint : "图片";
            return "\n[图片识别数据: " + label + " — " + ocrText.strip() + "]\n";

        } catch (Exception e) {
            log.warn("OCR 识别失败（已降级，不影响主流程）: {}", e.getMessage());
            return "";
        }
    }

    /**
     * 从 OpenAI-compatible 响应中提取文本内容
     */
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
