package fun.bujj.docaicompareserver.service.ai.rag;

import org.springframework.ai.document.Document;
import org.springframework.stereotype.Component;

import java.util.*;
import java.util.stream.Collectors;

/**
 * BM25 关键词检索器（纯内存实现）
 *
 * <p>
 * BM25（Best Match 25）是信息检索领域的经典算法，擅长处理：
 * <ul>
 * <li>精确的专有名词匹配（如合同编号、错误码）</li>
 * <li>特定数字或缩写的精确查找</li>
 * <li>向量检索语义漂移时的兜底</li>
 * </ul>
 *
 * <p>
 * 参数说明：
 * <ul>
 * <li>{@code k1 = 1.5}：词频饱和参数，控制词频对分数的影响上限</li>
 * <li>{@code b = 0.75}：文档长度归一化参数</li>
 * </ul>
 */
@Component
public class BM25Retriever {

    /** BM25 词频饱和参数 */
    private static final double K1 = 1.5;

    /** BM25 文档长度归一化参数 */
    private static final double B = 0.75;

    /**
     * 对候选文档列表进行 BM25 评分并排序
     *
     * @param query     用户查询词
     * @param documents 候选文档列表（通常来自向量检索的粗召回结果）
     * @return 按 BM25 分数降序排列的文档列表（分数存入 metadata 的 {@code bm25_score} 字段）
     */
    public List<Document> retrieve(String query, List<Document> documents) {
        if (query == null || query.isBlank() || documents == null || documents.isEmpty()) {
            return documents == null ? Collections.emptyList() : documents;
        }

        // 1. 分词
        List<String> queryTerms = tokenize(query);
        if (queryTerms.isEmpty())
            return documents;

        // 2. 构建倒排索引和文档统计
        List<List<String>> docTokensList = new ArrayList<>();
        for (Document doc : documents) {
            docTokensList.add(tokenize(doc.getText() != null ? doc.getText() : ""));
        }

        double avgDocLength = docTokensList.stream()
                .mapToInt(List::size)
                .average()
                .orElse(1.0);

        int N = documents.size();

        // 3. 计算每个文档的 BM25 分数
        List<Map.Entry<Document, Double>> scored = new ArrayList<>();
        for (int i = 0; i < documents.size(); i++) {
            List<String> docTokens = docTokensList.get(i);
            double score = computeBM25Score(queryTerms, docTokens, docTokensList, N, avgDocLength);

            // 将分数写入 metadata
            Document doc = documents.get(i);
            doc.getMetadata().put("bm25_score", score);
            scored.add(Map.entry(doc, score));
        }

        // 4. 按分数降序排列
        scored.sort((a, b) -> Double.compare(b.getValue(), a.getValue()));

        return scored.stream().map(Map.Entry::getKey).collect(Collectors.toList());
    }

    /**
     * 计算单个文档的 BM25 分数
     */
    private double computeBM25Score(List<String> queryTerms,
            List<String> docTokens,
            List<List<String>> allDocTokens,
            int N,
            double avgDocLength) {
        // 构建当前文档的词频表
        Map<String, Long> termFreq = docTokens.stream()
                .collect(Collectors.groupingBy(t -> t, Collectors.counting()));

        int docLength = docTokens.size();
        double score = 0.0;

        for (String term : queryTerms) {
            // 文档频率（DF）：有多少文档包含该词
            long df = allDocTokens.stream()
                    .filter(tokens -> tokens.contains(term))
                    .count();

            if (df == 0)
                continue;

            // IDF（逆文档频率）
            double idf = Math.log((N - df + 0.5) / (df + 0.5) + 1.0);

            // TF（词频）
            double tf = termFreq.getOrDefault(term, 0L);

            // BM25 公式
            double numerator = tf * (K1 + 1);
            double denominator = tf + K1 * (1 - B + B * docLength / avgDocLength);
            score += idf * (numerator / denominator);
        }

        return score;
    }

    /**
     * 简单分词：按空白字符和常见标点切分，转小写，过滤停用词
     */
    private List<String> tokenize(String text) {
        if (text == null || text.isBlank())
            return Collections.emptyList();

        // 按空白和标点切分（分两步处理 ASCII 和 CJK 标点，避免正则字符类解析问题）
        String normalized = text
                .replace('，', ' ').replace('。', ' ').replace('！', ' ')
                .replace('？', ' ').replace('、', ' ').replace('；', ' ')
                .replace('：', ' ').replace('\u201c', ' ').replace('\u201d', ' ')
                .replace('\u2018', ' ').replace('\u2019', ' ')
                .replace('【', ' ').replace('】', ' ')
                .replace('《', ' ').replace('》', ' ')
                .replace('（', ' ').replace('）', ' ');

        String[] rawTokens = normalized.split("[\\s()\\[\\]{},\\.!?;:\"'\\-_/\\\\]+");

        return Arrays.stream(rawTokens)
                .map(String::toLowerCase)
                .filter(t -> t.length() >= 1)
                .filter(t -> !STOP_WORDS.contains(t))
                .collect(Collectors.toList());
    }

    /** 常见中英文停用词 */
    private static final Set<String> STOP_WORDS = Set.of(
            "的", "了", "在", "是", "我", "有", "和", "就", "不", "人", "都", "一",
            "一个", "上", "也", "很", "到", "说", "要", "去", "你", "会", "着",
            "没有", "看", "好", "自己", "这", "那", "他", "她", "它", "们",
            "the", "a", "an", "is", "are", "was", "were", "be", "been", "being",
            "have", "has", "had", "do", "does", "did", "will", "would", "could",
            "should", "may", "might", "shall", "can", "need", "dare", "ought",
            "to", "of", "in", "for", "on", "with", "at", "by", "from", "as",
            "into", "through", "during", "before", "after", "above", "below",
            "and", "or", "but", "if", "then", "that", "this", "these", "those");
}
