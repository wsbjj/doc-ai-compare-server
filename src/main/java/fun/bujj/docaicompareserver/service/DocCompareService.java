package fun.bujj.docaicompareserver.service;

import com.fasterxml.jackson.core.json.JsonReadFeature;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import fun.bujj.docaicompareserver.model.dto.AiComparisonResultDTO;
import fun.bujj.docaicompareserver.model.dto.StreamEventDTO;
import fun.bujj.docaicompareserver.model.vo.ComparisonSummaryVO;
import fun.bujj.docaicompareserver.model.vo.DocCompareResponseVO;
import fun.bujj.docaicompareserver.utils.DocumentLoaderUtils;
import fun.bujj.docaicompareserver.utils.TextUtils;
import fun.bujj.docaicompareserver.utils.VectorMathUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.chat.prompt.PromptTemplate;
import org.springframework.ai.converter.BeanOutputConverter;
import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;

import java.util.*;
import java.util.concurrent.CompletableFuture;

@Slf4j
@Service
@RequiredArgsConstructor
public class DocCompareService {

    private final EmbeddingModel embeddingModel;
    private final ChatClient.Builder chatClientBuilder;

    // 相似度阈值 (低于此值的片段不进行 AI 对比)
    private static final double SIMILARITY_THRESHOLD = 0.78;
    // AI 分析每批次处理的片段数量
    private static final int BATCH_SIZE = 5;
    // 向量化每批次处理的文本数量 (防止请求包过大)
    private static final int EMBED_BATCH_SIZE = 5;

    // 内部记录类：存储片段对和初步的向量相似度分数
    private record SegmentPair(String textA, String textB, double vectorScore) {}

    /**
     * 【普通同步接口】核心入口：对比两个资源文件
     * (保留旧接口，以防需要一次性返回)
     */
    public DocCompareResponseVO compare(Resource resourceA, Resource resourceB) {
        // 1. 读取并分片
        List<Document> chunksA = DocumentLoaderUtils.loadAndSplit(resourceA);
        List<Document> chunksB = DocumentLoaderUtils.loadAndSplit(resourceB);
        log.info("分片完成. A: {}, B: {}", chunksA.size(), chunksB.size());

        // 2. 向量化
        List<float[]> vectorsA = embedDocuments(chunksA);
        List<float[]> vectorsB = embedDocuments(chunksB);

        // 3. 计算宏观相似度
        float[] meanA = VectorMathUtils.calculateMeanVector(vectorsA);
        float[] meanB = VectorMathUtils.calculateMeanVector(vectorsB);
        double globalScore = VectorMathUtils.cosineSimilarity(meanA, meanB);

        // 4. 寻找相似片段
        List<SegmentPair> allPairs = findSimilarSegments(chunksA, vectorsA, chunksB, vectorsB);

        // 5. 排序 (高相似度优先)
        allPairs.sort(Comparator.comparingDouble(SegmentPair::vectorScore).reversed());

        // 6. 分批 AI 分析
        List<DocCompareResponseVO.SegmentAnalysis> analysisResults = batchAnalyzeWithAi(allPairs);

        // 7. 封装返回
        return DocCompareResponseVO.builder()
                .globalVectorSimilarity(globalScore * 100)
                .totalSimilarSegments(allPairs.size())
                .details(analysisResults)
                .build();
    }

    /**
     * 【流式处理接口】核心入口
     * 立即返回 Flux，后台异步线程处理业务逻辑，实现真正的流式响应
     */
    public Flux<StreamEventDTO> compareStream(Resource resourceA, Resource resourceB) {
        // 使用 Flux.create 创建手动推送的流
        return Flux.<StreamEventDTO>create(sink -> {

            // 【非常重要】启动异步线程处理，避免阻塞 Controller 的主线程
            CompletableFuture.runAsync(() -> {
                try {
                    // 1. 发送初始状态事件
                    sink.next(new StreamEventDTO("INFO", "正在解析文档内容..."));
                    log.info("异步线程开始处理流式对比...");

                    // 2. 读取与分片 (耗时操作)
                    List<Document> chunksA = DocumentLoaderUtils.loadAndSplit(resourceA);
                    List<Document> chunksB = DocumentLoaderUtils.loadAndSplit(resourceB);
                    sink.next(new StreamEventDTO("INFO", String.format("文档解析完成，共切分为 A:%d / B:%d 个片段", chunksA.size(), chunksB.size())));

                    // 3. 向量化 (耗时操作)
                    sink.next(new StreamEventDTO("INFO", "正在进行向量化计算..."));
                    List<float[]> vectorsA = embedDocuments(chunksA);
                    List<float[]> vectorsB = embedDocuments(chunksB);

                    // 4. 计算宏观相似度 & 匹配片段
                    float[] meanA = VectorMathUtils.calculateMeanVector(vectorsA);
                    float[] meanB = VectorMathUtils.calculateMeanVector(vectorsB);
                    double globalScore = VectorMathUtils.cosineSimilarity(meanA, meanB);

                    List<SegmentPair> allPairs = findSimilarSegments(chunksA, vectorsA, chunksB, vectorsB);
                    allPairs.sort(Comparator.comparingDouble(SegmentPair::vectorScore).reversed());

                    // --- 【推送第一条数据事件】：统计概览 (SUMMARY) ---
                    ComparisonSummaryVO summary = ComparisonSummaryVO.builder()
                            .globalVectorSimilarity(globalScore * 100)
                            .totalSimilarSegments(allPairs.size())
                            .build();
                    sink.next(new StreamEventDTO("SUMMARY", summary));
                    sink.next(new StreamEventDTO("INFO", String.format("发现 %d 组相似片段，开始 AI 深度分析...", allPairs.size())));

                    // 5. 分批 AI 分析并【逐批推送】 (最耗时步骤)
                    if (!allPairs.isEmpty()) {
                        streamBatchAnalyze(allPairs, sink);
                    } else {
                        sink.next(new StreamEventDTO("INFO", "未发现足够相似的片段，无需 AI 介入。"));
                    }

                    // 6. 结束流
                    sink.next(new StreamEventDTO("DONE", "对比流程结束"));
                    sink.complete(); // 关闭流

                } catch (Exception e) {
                    log.error("流式处理发生异常", e);
                    // 向前端推送错误信息，而不是直接断开连接
                    sink.error(e);
                }
            });

        });
    }

    // ================== 核心业务逻辑方法 ==================

    /**
     * 向量检索寻找相似片段
     */
    private List<SegmentPair> findSimilarSegments(List<Document> chunksA, List<float[]> vectorsA,
                                                  List<Document> chunksB, List<float[]> vectorsB) {
        List<SegmentPair> pairs = new ArrayList<>();
        for (int i = 0; i < chunksA.size(); i++) {
            float[] vA = vectorsA.get(i);
            double maxScore = -1;
            int bestMatchIndex = -1;

            for (int j = 0; j < chunksB.size(); j++) {
                double score = VectorMathUtils.cosineSimilarity(vA, vectorsB.get(j));
                if (score > maxScore) {
                    maxScore = score;
                    bestMatchIndex = j;
                }
            }

            if (maxScore >= SIMILARITY_THRESHOLD) {
                pairs.add(new SegmentPair(
                        chunksA.get(i).getText(),
                        chunksB.get(bestMatchIndex).getText(),
                        maxScore
                ));
            }
        }
        return pairs;
    }

    /**
     * 【流式专用】分批调用 AI，每处理完一批，就向 sink 推送一次数据
     */
    private void streamBatchAnalyze(List<SegmentPair> allPairs, reactor.core.publisher.FluxSink<StreamEventDTO> sink) {
        int totalSize = allPairs.size();
        int totalBatches = (int) Math.ceil((double) totalSize / BATCH_SIZE);

        for (int i = 0; i < totalSize; i += BATCH_SIZE) {
            int currentBatch = (i / BATCH_SIZE) + 1;
            // 通知前端进度
            sink.next(new StreamEventDTO("INFO", String.format("正在进行 AI 分析: 第 %d/%d 批...", currentBatch, totalBatches)));

            int end = Math.min(i + BATCH_SIZE, totalSize);
            List<SegmentPair> batchPairs = allPairs.subList(i, end);

            try {
                // 调用 AI (这是最耗时的一步)
                List<AiComparisonResultDTO> batchAiResults = callAiForBatch(batchPairs);

                if (batchAiResults != null) {
                    for (AiComparisonResultDTO aiRes : batchAiResults) {
                        int localIndex = aiRes.getIndex() - 1;
                        // 校验索引防止 AI 幻觉越界
                        if (localIndex >= 0 && localIndex < batchPairs.size()) {
                            SegmentPair pair = batchPairs.get(localIndex);

                            // 构建 VO 对象
                            DocCompareResponseVO.SegmentAnalysis analysisVO = DocCompareResponseVO.SegmentAnalysis.builder()
                                    .id(i + localIndex + 1) // 全局 ID
                                    .vectorScore(pair.vectorScore() * 100)
                                    .aiScore(aiRes.getSimilarityScore())
                                    .textA(TextUtils.limitText(pair.textA(), 200)) // 限制返回文本长度
                                    .textB(TextUtils.limitText(pair.textB(), 200))
                                    .analysis(aiRes.getAnalysis())
                                    .conclusion(aiRes.getConclusion())
                                    .riskLevel(aiRes.getSimilarityScore() < 60 ? "HIGH_RISK" : "NORMAL")
                                    .build();

                            // --- 【推送数据事件】：单条详情 (DETAIL) ---
                            // 只要 AI 处理完，前端立刻就能收到这一条
                            sink.next(new StreamEventDTO("DETAIL", analysisVO));
                        }
                    }
                }
            } catch (Exception e) {
                log.error("第 {} 批次流式分析失败", currentBatch, e);
                sink.next(new StreamEventDTO("INFO", String.format("⚠️ 第 %d 批次 AI 分析失败，跳过...", currentBatch)));
                // 不抛出异常，继续处理下一批
            }
        }
    }

    /**
     * 【同步专用】一次性返回所有 AI 分析结果
     */
    private List<DocCompareResponseVO.SegmentAnalysis> batchAnalyzeWithAi(List<SegmentPair> allPairs) {
        List<DocCompareResponseVO.SegmentAnalysis> finalResults = new ArrayList<>();
        int totalSize = allPairs.size();
        if (totalSize == 0) return finalResults;

        log.info("开始 AI 分析，共 {} 条数据", totalSize);

        for (int i = 0; i < totalSize; i += BATCH_SIZE) {
            int end = Math.min(i + BATCH_SIZE, totalSize);
            List<SegmentPair> batchPairs = allPairs.subList(i, end);
            try {
                List<AiComparisonResultDTO> batchAiResults = callAiForBatch(batchPairs);
                if (batchAiResults != null) {
                    for (AiComparisonResultDTO aiRes : batchAiResults) {
                        int localIndex = aiRes.getIndex() - 1;
                        if (localIndex >= 0 && localIndex < batchPairs.size()) {
                            SegmentPair pair = batchPairs.get(localIndex);
                            finalResults.add(DocCompareResponseVO.SegmentAnalysis.builder()
                                    .id(i + localIndex + 1)
                                    .vectorScore(pair.vectorScore() * 100)
                                    .aiScore(aiRes.getSimilarityScore())
                                    .textA(TextUtils.limitText(pair.textA(), 200))
                                    .textB(TextUtils.limitText(pair.textB(), 200))
                                    .analysis(aiRes.getAnalysis())
                                    .conclusion(aiRes.getConclusion())
                                    .riskLevel(aiRes.getSimilarityScore() < 60 ? "HIGH_RISK" : "NORMAL")
                                    .build());
                        }
                    }
                }
            } catch (Exception e) {
                log.error("AI 分析批次失败", e);
            }
        }
        return finalResults;
    }

    /**
     * 核心方法：构造 Prompt 并调用 AI
     */
    private List<AiComparisonResultDTO> callAiForBatch(List<SegmentPair> batchPairs) {
        StringBuilder context = new StringBuilder();
        for (int k = 0; k < batchPairs.size(); k++) {
            context.append(String.format("""
            --- 第 %d 组 ---
            [A]: %s
            [B]: %s
            """, k + 1,
                    TextUtils.limitText(batchPairs.get(k).textA(), 300),
                    TextUtils.limitText(batchPairs.get(k).textB(), 300)));
        }

        BeanOutputConverter<List<AiComparisonResultDTO>> converter =
                new BeanOutputConverter<>(new ParameterizedTypeReference<>() {});

        String promptText = """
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

        PromptTemplate template = new PromptTemplate(promptText);
        Prompt prompt = template.create(Map.of(
                "context", context.toString(),
                "format", converter.getFormat()
        ));

        // 1. 获取原始字符串
        String rawContent = chatClientBuilder.build().prompt(prompt).call().content();

        // 2. 强力清洗 & 宽容解析 (解决 AI 返回格式不标准问题)
        try {
            return parseJsonLeniently(rawContent);
        } catch (Exception e) {
            log.error("JSON 解析失败，原始内容:\n{}", rawContent);
            throw new RuntimeException("AI 返回的 JSON 无法解析", e);
        }
    }

    /**
     * 修改后的向量化方法：增加分批处理，防止请求包过大导致 Connection Reset
     */
    private List<float[]> embedDocuments(List<Document> docs) {
        if (docs.isEmpty()) return new ArrayList<>();

        List<float[]> allEmbeddings = new ArrayList<>();
        List<String> allTexts = docs.stream().map(Document::getText).toList();
        int total = allTexts.size();

        for (int i = 0; i < total; i += EMBED_BATCH_SIZE) {
            int end = Math.min(i + EMBED_BATCH_SIZE, total);
            List<String> batchTexts = allTexts.subList(i, end);

            try {
                // 发送小批次请求
                List<float[]> batchEmbeddings = embeddingModel.embed(batchTexts);
                allEmbeddings.addAll(batchEmbeddings);
            } catch (Exception e) {
                log.error("向量化批次 [{} - {}] 失败: {}", i, end, e.getMessage());
                throw new RuntimeException("向量化服务连接失败，请检查网络或 Token 余额", e);
            }
        }
        return allEmbeddings;
    }

    /**
     * 【容错】配置一个“宽容”的 ObjectMapper 来解析不规范的 JSON
     */
    private List<AiComparisonResultDTO> parseJsonLeniently(String raw) throws Exception {
        String jsonString = extractJsonArray(raw);
        ObjectMapper lenientMapper = JsonMapper.builder()
                .enable(JsonReadFeature.ALLOW_UNQUOTED_FIELD_NAMES) // 允许无引号字段
                .enable(JsonReadFeature.ALLOW_SINGLE_QUOTES)        // 允许单引号
                .enable(JsonReadFeature.ALLOW_JAVA_COMMENTS)        // 允许注释
                .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false)
                .build();

        return lenientMapper.readValue(jsonString, new TypeReference<List<AiComparisonResultDTO>>() {});
    }

    /**
     * 提取字符串中第一个 [ 和最后一个 ] 之间的内容
     */
    private String extractJsonArray(String raw) {
        if (raw == null) return "[]";
        int start = raw.indexOf("[");
        int end = raw.lastIndexOf("]");
        if (start == -1 || end == -1 || start > end) {
            return raw.replace("```json", "").replace("```", "").trim();
        }
        return raw.substring(start, end + 1);
    }
}