package fun.bujj.docaicompareserver.service.ai.tool;

import fun.bujj.docaicompareserver.common.utils.VectorMathUtils;
import fun.bujj.docaicompareserver.model.dto.AiComparisonResultDTO;
import fun.bujj.docaicompareserver.model.vo.DocCompareResponseVO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.chat.prompt.PromptTemplate;
import org.springframework.ai.converter.BeanOutputConverter;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * Spring AI Agent 工具集，暴露给大模型进行工具调用。
 * 为了简化集成，提供一个原子工具：输入两组分片文本，完成向量比对 + AI 分析，并返回统一的 VO。
 *
 * <p>
 * 工具方法为无共享可变状态设计，比对参数均由调用方传入，可多线程并发调用。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class CompareAgentTools {

    private final EmbeddingModel embeddingModel;
    private final ChatClient.Builder chatClientBuilder;

    // 统一的长度限制常量
    private static final int LEN_DETAIL = 200;   // 返回详情中文字段最大长度
    private static final int LEN_CONTEXT = 300;  // 发送给 AI 的上下文片段最大长度

    private static final double SIMILARITY_THRESHOLD = 0.78;
    private static final int BATCH_SIZE = 5;
    private static final int EMBED_BATCH_SIZE = 5;

    // 记录匹配片段
    record SegmentPair(String textA, String textB, double vectorScore) {}

    /**
     * 对两组片段文本进行比对分析，返回统一结果。
     * 期望被大模型通过“工具调用”方式触发。
     */
    @Tool(name = "compare_segments", description = "对两组文档片段进行比对，返回总体相似度与逐段 AI 分析")
    public DocCompareResponseVO compareSegments(List<String> segmentsA, List<String> segmentsB) {
        if (segmentsA == null) segmentsA = List.of();
        if (segmentsB == null) segmentsB = List.of();
        if (segmentsA.isEmpty() || segmentsB.isEmpty()) {
            return DocCompareResponseVO.builder()
                    .globalVectorSimilarity(0)
                    .totalSimilarSegments(0)
                    .details(List.of())
                    .build();
        }

        // 1) 向量化
        List<float[]> vectorsA = embedTexts(segmentsA);
        List<float[]> vectorsB = embedTexts(segmentsB);

        // 2) 计算宏观相似度
        float[] meanA = VectorMathUtils.calculateMeanVector(vectorsA);
        float[] meanB = VectorMathUtils.calculateMeanVector(vectorsB);
        double globalScore = VectorMathUtils.cosineSimilarity(meanA, meanB);

        // 3) 匹配相似片段
        List<SegmentPair> allPairs = findSimilarSegments(segmentsA, vectorsA, segmentsB, vectorsB);
        allPairs.sort(Comparator.comparingDouble(SegmentPair::vectorScore).reversed());

        // 4) AI 分析
        List<DocCompareResponseVO.SegmentAnalysis> analyses = batchAnalyzeWithAi(allPairs);

        return DocCompareResponseVO.builder()
                .globalVectorSimilarity(globalScore * 100)
                .totalSimilarSegments(allPairs.size())
                .details(analyses)
                .build();
    }

    private List<float[]> embedTexts(List<String> texts) {
        if (texts == null || texts.isEmpty()) return List.of();
        List<float[]> all = new ArrayList<>();
        for (int i = 0; i < texts.size(); i += EMBED_BATCH_SIZE) {
            int end = Math.min(i + EMBED_BATCH_SIZE, texts.size());
            List<String> batch = texts.subList(i, end);
            List<float[]> batchEmbeddings = embeddingModel.embed(batch);
            all.addAll(batchEmbeddings);
        }
        return all;
    }

    private List<SegmentPair> findSimilarSegments(List<String> segA, List<float[]> vecA,
                                                  List<String> segB, List<float[]> vecB) {
        List<SegmentPair> pairs = new ArrayList<>();
        for (int i = 0; i < segA.size(); i++) {
            float[] vA = vecA.get(i);
            double best = -1; int bestIndex = -1;
            for (int j = 0; j < segB.size(); j++) {
                double s = VectorMathUtils.cosineSimilarity(vA, vecB.get(j));
                if (s > best) { best = s; bestIndex = j; }
            }
            if (best >= SIMILARITY_THRESHOLD && bestIndex >= 0) {
                pairs.add(new SegmentPair(segA.get(i), segB.get(bestIndex), best));
            }
        }
        return pairs;
    }

    private List<DocCompareResponseVO.SegmentAnalysis> batchAnalyzeWithAi(List<SegmentPair> allPairs) {
        List<DocCompareResponseVO.SegmentAnalysis> results = new ArrayList<>();
        if (allPairs.isEmpty()) return results;

        for (int i = 0; i < allPairs.size(); i += BATCH_SIZE) {
            int end = Math.min(i + BATCH_SIZE, allPairs.size());
            List<SegmentPair> batch = allPairs.subList(i, end);
            List<AiComparisonResultDTO> aiList = callAiForBatch(batch);
            if (aiList == null) continue;
            for (AiComparisonResultDTO aiRes : aiList) {
                int local = aiRes.getIndex() - 1;
                if (local < 0 || local >= batch.size()) continue;
                SegmentPair pair = batch.get(local);
                results.add(DocCompareResponseVO.SegmentAnalysis.builder()
                        .id(i + local + 1)
                        .vectorScore(pair.vectorScore() * 100)
                        .aiScore(aiRes.getSimilarityScore())
                        .textA(limitDetail(pair.textA()))
                        .textB(limitDetail(pair.textB()))
                        .analysis(aiRes.getAnalysis())
                        .conclusion(aiRes.getConclusion())
                        .riskLevel(aiRes.getSimilarityScore() < 60 ? "HIGH_RISK" : "NORMAL")
                        .build());
            }
        }
        return results;
    }

    private List<AiComparisonResultDTO> callAiForBatch(List<SegmentPair> batchPairs) {
        StringBuilder context = new StringBuilder();
        for (int k = 0; k < batchPairs.size(); k++) {
            SegmentPair p = batchPairs.get(k);
            context.append(String.format("""
                    --- 第 %d 组 ---
                    [A]: %s
                    [B]: %s
                    """, k + 1, limitContext(p.textA()), limitContext(p.textB())));
        }

        BeanOutputConverter<List<AiComparisonResultDTO>> converter = new BeanOutputConverter<>(
                new ParameterizedTypeReference<>() {});

        String tpl = """
                对比以下文本片段，并返回 JSON 数组。

                【评分标准】(similarity_score 0-100)：
                - 0-59分：关键数值、逻辑突变 (高危)。
                - 100分：完全一致。

                【待分析内容】：
                {context}

                【输出要求】：
                1. 只输出 JSON 数组，不要包含 Markdown 标记。
                2. 确保所有字段名都有双引号。

                {format}
                """;

        PromptTemplate template = new PromptTemplate(tpl);
        Prompt prompt = template.create(Map.of("context", context.toString(), "format", converter.getFormat()));
        String raw = chatClientBuilder.build().prompt(prompt).call().content();
        try {
            return fun.bujj.docaicompareserver.common.utils.JsonLenient.parseList(raw);
        } catch (Exception e) {
            log.error("Agent 工具 AI 解析失败, 原始内容:\n{}", raw, e);
            return List.of();
        }
    }

    private static String limit(String s, int max) {
        if (s == null) return "";
        return s.length() <= max ? s : s.substring(0, max);
    }

    // 提取出来的统一长度控制方法（位于“地下”/类底部）
    private static String limitDetail(String s) {
        return limit(s, LEN_DETAIL);
    }

    private static String limitContext(String s) {
        return limit(s, LEN_CONTEXT);
    }
}

