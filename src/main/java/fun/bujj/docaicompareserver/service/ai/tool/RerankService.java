package fun.bujj.docaicompareserver.service.ai.tool;

import fun.bujj.docaicompareserver.model.dto.RerankRequestDTO; // 【修改】引入 DTO
import fun.bujj.docaicompareserver.model.dto.RerankResponseDTO; // 【修改】引入 DTO
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.document.Document;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class RerankService {

    @Value("${spring.ai.openai.api-key}")
    private String apiKey;

    @Value("${spring.ai.openai.base-url}")
    private String baseUrl;

    @Value("${spring.ai.rerank.model:Qwen/Qwen3-Reranker-0.6B}")
    private String rerankModel;

    /**
     * 对文档列表进行重排序
     * 
     * @param query       用户查询词
     * @param initialDocs 向量检索回来的粗排文档
     * @return 重排序后的文档
     */
    public List<Document> rerank(String query, List<Document> initialDocs) {
        if (initialDocs == null || initialDocs.isEmpty()) {
            return new ArrayList<>();
        }

        try {
            // 1. 提取文档文本列表
            List<String> docTexts = initialDocs.stream()
                    .map(Document::getText)
                    .collect(Collectors.toList());

            // 2. 构建请求 DTO
            String rerankUrl = baseUrl.replace("/v1", "") + "/v1/rerank";

            // 【修改】使用 RerankRequestDTO
            RerankRequestDTO request = RerankRequestDTO.builder()
                    .model(rerankModel)
                    .query(query)
                    .documents(docTexts)
                    .topN(initialDocs.size())
                    .returnDocuments(false)
                    .build();

            // 3. 发起 HTTP 请求
            RestClient restClient = RestClient.builder()
                    .defaultHeader("Authorization", "Bearer " + apiKey)
                    .build();

            // 【修改】接收 RerankResponseDTO
            RerankResponseDTO response = restClient.post()
                    .uri(rerankUrl)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(request)
                    .retrieve()
                    .body(RerankResponseDTO.class);

            if (response == null || response.getResults() == null) {
                log.warn("Rerank 响应为空，返回原始列表");
                return initialDocs;
            }

            // 4. 根据 Rerank 结果重新组装列表
            List<Document> rerankedDocs = new ArrayList<>();

            // 【修改】遍历 RerankResponseDTO.Result
            for (RerankResponseDTO.Result res : response.getResults()) {
                // 根据 index 找回原始文档
                Document originalDoc = initialDocs.get(res.getIndex());

                // 将 Rerank 分数存入 Metadata
                originalDoc.getMetadata().put("rerank_score", res.getRelevanceScore());

                // 为了兼容 Controller 的 score = 1 - distance 逻辑
                double newDistance = 1.0 - res.getRelevanceScore();
                originalDoc.getMetadata().put("distance", newDistance);

                rerankedDocs.add(originalDoc);
            }

            // 5. 按分数降序排列
            rerankedDocs.sort((d1, d2) -> {
                Double s1 = (Double) d1.getMetadata().get("rerank_score");
                Double s2 = (Double) d2.getMetadata().get("rerank_score");
                return s2.compareTo(s1);
            });

            return rerankedDocs;

        } catch (Exception e) {
            log.error("Rerank 服务调用失败，降级为返回原始向量结果", e);
            return initialDocs;
        }
    }
}
