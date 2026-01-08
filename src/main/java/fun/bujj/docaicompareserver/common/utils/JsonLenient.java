package fun.bujj.docaicompareserver.common.utils;

import com.fasterxml.jackson.core.json.JsonReadFeature;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import fun.bujj.docaicompareserver.model.dto.AiComparisonResultDTO;

import java.util.List;

/**
 * 宽容 JSON 解析工具，允许解析带有 Markdown 包裹、单引号、无引号字段的返回。
 */
public class JsonLenient {

    private static final ObjectMapper MAPPER = JsonMapper.builder()
            .enable(JsonReadFeature.ALLOW_UNQUOTED_FIELD_NAMES)
            .enable(JsonReadFeature.ALLOW_SINGLE_QUOTES)
            .enable(JsonReadFeature.ALLOW_JAVA_COMMENTS)
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false)
            .build();

    public static List<AiComparisonResultDTO> parseList(String raw) throws Exception {
        String json = extractFirstJsonArray(raw);
        return MAPPER.readValue(json, new TypeReference<List<AiComparisonResultDTO>>() {});
    }

    private static String extractFirstJsonArray(String raw) {
        if (raw == null) return "[]";
        String cleaned = raw.replace("```json", "").replace("```", "").trim();
        int s = cleaned.indexOf('[');
        int e = cleaned.lastIndexOf(']');
        if (s == -1 || e == -1 || s > e) return cleaned;
        return cleaned.substring(s, e + 1);
    }
}

