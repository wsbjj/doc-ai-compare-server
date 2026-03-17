package fun.bujj.docaicompareserver.service.ai.rag;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.Filter;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.stream.Collectors;

/**
 * 混合检索服务（Hybrid Search）
 *
 * <p>
 * 融合策略：向量检索（Vector Search）+ 关键词检索（BM25），
 * 通过 <b>Reciprocal Rank Fusion（RRF）</b> 算法合并两路结果。
 *
 * <pre>
 * 向量检索 (topK*4) ──┐
 *                     ├──► RRF 融合 ──► 返回 topK 候选集
 * BM25 检索 (topK*4) ─┘
 * </pre>
 *
 * <p>
 * RRF 公式：{@code score(d) = Σ 1 / (k + rank(d))}，其中 k=60（标准值）。
 * 两路检索权重相等，各占 50%。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class HybridSearchService {

    private final VectorStore vectorStore;
    private final BM25Retriever bm25Retriever;

    /** RRF 平滑常数（标准值为 60） */
    private static final int RRF_K = 60;

    /**
     * 执行混合检索
     *
     * @param query            用户查询词
     * @param topK             最终返回的文档数量
     * @param filterExpression 向量检索的过滤条件（可为 null）
     * @return 融合后按 RRF 分数排序的文档列表
     */
    public List<Document> search(String query, int topK, Filter.Expression filterExpression) {
        int candidateSize = topK * 4;

        // ── 第一路：向量检索 ──────────────────────────────────────────────
        SearchRequest.Builder vectorRequestBuilder = SearchRequest.builder()
                .query(query)
                .topK(candidateSize)
                .similarityThreshold(0.1); // 低门槛，先捞上来再融合

        if (filterExpression != null) {
            vectorRequestBuilder.filterExpression(filterExpression);
        }

        List<Document> vectorResults;
        try {
            vectorResults = vectorStore.similaritySearch(vectorRequestBuilder.build());
        } catch (Exception e) {
            log.warn("向量检索失败，降级为空列表: {}", e.getMessage());
            vectorResults = Collections.emptyList();
        }

        if (vectorResults == null || vectorResults.isEmpty()) {
            log.debug("向量检索无结果，返回空列表");
            return Collections.emptyList();
        }

        // ── 第二路：BM25 检索（在向量候选集上重新评分排序）────────────────
        // 注意：BM25 在向量召回的候选集上运行，不是全量文档
        // 这样既保证了效率，又引入了关键词精排能力
        List<Document> bm25Results = bm25Retriever.retrieve(query, new ArrayList<>(vectorResults));

        // ── RRF 融合 ─────────────────────────────────────────────────────
        List<Document> merged = reciprocalRankFusion(vectorResults, bm25Results, topK);

        log.debug("混合检索完成: vector={}, bm25={}, merged={}",
                vectorResults.size(), bm25Results.size(), merged.size());

        return merged;
    }

    /**
     * Reciprocal Rank Fusion（RRF）算法
     *
     * <p>
     * 对两路排序列表中的每个文档，计算其 RRF 分数并合并。
     * 使用文档 ID 作为去重 key。
     *
     * @param list1 第一路检索结果（向量检索）
     * @param list2 第二路检索结果（BM25）
     * @param topK  最终返回数量
     * @return 融合后的文档列表
     */
    private List<Document> reciprocalRankFusion(List<Document> list1,
            List<Document> list2,
            int topK) {
        // 用 Map 累积每个文档的 RRF 分数，key 为文档 ID
        Map<String, Double> rrfScores = new LinkedHashMap<>();
        // 保存文档引用（优先使用 list1 中的版本，因为它包含向量距离 metadata）
        Map<String, Document> docMap = new LinkedHashMap<>();

        // 处理第一路（向量检索）
        for (int rank = 0; rank < list1.size(); rank++) {
            Document doc = list1.get(rank);
            String id = getDocumentKey(doc);
            double rrfScore = 1.0 / (RRF_K + rank + 1);
            rrfScores.merge(id, rrfScore, (a, b) -> a + b);
            docMap.putIfAbsent(id, doc);
        }

        // 处理第二路（BM25）
        for (int rank = 0; rank < list2.size(); rank++) {
            Document doc = list2.get(rank);
            String id = getDocumentKey(doc);
            double rrfScore = 1.0 / (RRF_K + rank + 1);
            rrfScores.merge(id, rrfScore, (a, b) -> a + b);
            docMap.putIfAbsent(id, doc);
        }

        // 按 RRF 分数降序排列，取前 topK
        return rrfScores.entrySet().stream()
                .sorted(Map.Entry.<String, Double>comparingByValue().reversed())
                .limit(topK)
                .map(entry -> {
                    Document doc = docMap.get(entry.getKey());
                    // 将 RRF 分数写入 metadata，方便调试
                    doc.getMetadata().put("rrf_score", entry.getValue());
                    return doc;
                })
                .collect(Collectors.toList());
    }

    /**
     * 获取文档的唯一标识 key（优先使用 Spring AI 的内置 ID，其次用文本哈希）
     */
    private String getDocumentKey(Document doc) {
        // Spring AI Document 有内置 ID
        if (doc.getId() != null && !doc.getId().isBlank()) {
            return doc.getId();
        }
        // 兜底：用文本内容的哈希
        String text = doc.getText();
        return text != null ? String.valueOf(text.hashCode()) : UUID.randomUUID().toString();
    }
}
