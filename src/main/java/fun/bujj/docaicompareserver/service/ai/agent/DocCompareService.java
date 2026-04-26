package fun.bujj.docaicompareserver.service.ai.agent;

import com.fasterxml.jackson.core.json.JsonReadFeature;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import fun.bujj.docaicompareserver.model.dto.AiComparisonResultDTO;
import fun.bujj.docaicompareserver.model.dto.DocCompareSaveDTO;
import fun.bujj.docaicompareserver.model.dto.StreamEventDTO;
import fun.bujj.docaicompareserver.model.entity.DocCompareLog;
import fun.bujj.docaicompareserver.model.vo.ComparisonSummaryVO;
import fun.bujj.docaicompareserver.model.vo.DocCompareResponseVO;
import fun.bujj.docaicompareserver.common.utils.DocumentLoaderUtils;
import fun.bujj.docaicompareserver.common.utils.TextUtils;
import fun.bujj.docaicompareserver.common.utils.VectorMathUtils;
import fun.bujj.docaicompareserver.config.DocCompareStreamExecutorConfig;
import fun.bujj.docaicompareserver.service.MinioService;
import fun.bujj.docaicompareserver.service.biz.CompareReportPdfService;
import fun.bujj.docaicompareserver.service.biz.DocCompareLogService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.chat.prompt.PromptTemplate;
import org.springframework.ai.converter.BeanOutputConverter;
import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;
import org.springframework.util.DigestUtils;
import org.springframework.util.StringUtils;
import reactor.core.publisher.Flux;
import reactor.core.publisher.FluxSink;

import java.io.IOException;
import java.net.SocketException;
import java.math.BigDecimal;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * 文档比对核心服务。
 *
 * <p>
 * <b>并发安全：</b>不在此单例中保存「当前请求/当前比对」等可变状态；流式结果仅通过 {@link reactor.core.publisher.FluxSink}
 * 向下游推送，且后台任务运行在专用线程池 {@link DocCompareStreamExecutorConfig}，避免与全局 ForkJoinPool 混用。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DocCompareService {

    private final EmbeddingModel embeddingModel;
    private final ChatClient.Builder chatClientBuilder;

    private final DocCompareLogService docCompareLogService;

    private final CompareReportPdfService compareReportPdfService;

    private final MinioService minioService;

    @Qualifier(DocCompareStreamExecutorConfig.BEAN_NAME)
    private final Executor docCompareStreamExecutor;

    // 相似度阈值 (低于此值的片段不进行 AI 对比)
    private static final double SIMILARITY_THRESHOLD = 0.78;
    // AI 分析每批次处理的片段数量
    private static final int BATCH_SIZE = 5;
    // 向量化每批次处理的文本数量 (防止请求包过大)
    private static final int EMBED_BATCH_SIZE = 5;

    // 内部记录类：存储片段对和初步的向量相似度分数
    private record SegmentPair(String textA, String textB, double vectorScore) {
    }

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
     * 同步对比完成后落库（与流式路径共用 {@link #saveToDatabase}）。
     * <p>
     * 会再次解析文档以统计总字数，与流式落库口径一致。
     */
    public void persistSyncCompareLog(String idA, String idB, DocCompareResponseVO response,
            Resource resourceA, Resource resourceB, long startTimeMs, String ownerLoginId) throws IOException {
        List<Document> chunksA = DocumentLoaderUtils.loadAndSplit(resourceA);
        List<Document> chunksB = DocumentLoaderUtils.loadAndSplit(resourceB);
        int totalWords = chunksA.stream().mapToInt(d -> Objects.requireNonNull(d.getText()).length()).sum()
                + chunksB.stream().mapToInt(d -> Objects.requireNonNull(d.getText()).length()).sum();
        double globalScore01 = response.getGlobalVectorSimilarity() / 100.0;
        List<AiComparisonResultDTO> aiResults = mapSyncDetailsToAiResults(response);
        String uploadNameA = uploadOriginalFileName(resourceA);
        String uploadNameB = uploadOriginalFileName(resourceB);
        String createBy = StringUtils.hasText(ownerLoginId) ? ownerLoginId.trim() : null;
        List<DocCompareResponseVO.SegmentAnalysis> reportSegs = response.getDetails() != null
                ? response.getDetails()
                : List.of();
        saveToDatabase(idA, idB, startTimeMs, totalWords, globalScore01, aiResults, uploadNameA, uploadNameB,
                createBy, reportSegs, response.getGlobalVectorSimilarity(), response.getTotalSimilarSegments());
    }

    private static List<AiComparisonResultDTO> mapSyncDetailsToAiResults(DocCompareResponseVO response) {
        if (response == null || response.getDetails() == null || response.getDetails().isEmpty()) {
            return List.of();
        }
        List<AiComparisonResultDTO> out = new ArrayList<>(response.getDetails().size());
        for (DocCompareResponseVO.SegmentAnalysis d : response.getDetails()) {
            AiComparisonResultDTO dto = new AiComparisonResultDTO();
            dto.setIndex(d.getId());
            dto.setSimilarityScore(d.getAiScore());
            dto.setAnalysis(d.getAnalysis());
            dto.setConclusion(d.getConclusion());
            out.add(dto);
        }
        return out;
    }

    /**
     * 【流式处理接口-带ID】核心入口
     * 使用已识别/匹配的文档ID进行比对与落库
     */
    public Flux<StreamEventDTO> compareStream(String idA, Resource resourceA, String idB, Resource resourceB,
            String ownerLoginId) {
        final String createBy = StringUtils.hasText(ownerLoginId) ? ownerLoginId.trim() : null;
        return Flux.<StreamEventDTO>create(sink -> {
            String traceId = UUID.randomUUID().toString();
            CompletableFuture.runAsync(() -> {
                long startTime = System.currentTimeMillis();
                try {
                    log.info("流式比对开始 traceId={}, idA={}, idB={}, createBy={}", traceId, idA, idB, createBy);
                    sink.next(StreamEventDTO.of(traceId, "INFO", "正在解析文档内容..."));

                    List<Document> chunksA = DocumentLoaderUtils.loadAndSplit(resourceA);
                    List<Document> chunksB = DocumentLoaderUtils.loadAndSplit(resourceB);
                    sink.next(StreamEventDTO.of(traceId, "INFO",
                            String.format("文档解析完成，共切分为 A:%d / B:%d 个片段", chunksA.size(), chunksB.size())));

                    sink.next(StreamEventDTO.of(traceId, "INFO", "正在进行向量化计算..."));
                    List<float[]> vectorsA = embedDocuments(chunksA);
                    List<float[]> vectorsB = embedDocuments(chunksB);

                    float[] meanA = VectorMathUtils.calculateMeanVector(vectorsA);
                    float[] meanB = VectorMathUtils.calculateMeanVector(vectorsB);
                    double globalScore = VectorMathUtils.cosineSimilarity(meanA, meanB);

                    List<SegmentPair> allPairs = findSimilarSegments(chunksA, vectorsA, chunksB, vectorsB);
                    allPairs.sort(Comparator.comparingDouble(SegmentPair::vectorScore).reversed());

                    ComparisonSummaryVO summary = ComparisonSummaryVO.builder()
                            .globalVectorSimilarity(globalScore * 100)
                            .totalSimilarSegments(allPairs.size())
                            .build();
                    sink.next(StreamEventDTO.of(traceId, "SUMMARY", summary));
                    sink.next(StreamEventDTO.of(traceId, "INFO",
                            String.format("发现 %d 组相似片段，开始 AI 深度分析...", allPairs.size())));

                    List<AiComparisonResultDTO> resultCollector = new ArrayList<>();
                    List<DocCompareResponseVO.SegmentAnalysis> segmentRows = new ArrayList<>();
                    if (!allPairs.isEmpty()) {
                        streamBatchAnalyze(traceId, allPairs, sink, resultCollector, segmentRows);
                    } else {
                        sink.next(StreamEventDTO.of(traceId, "INFO", "未发现足够相似的片段，无需 AI 介入。"));
                    }

                    // 计算总字数并落库（使用真实ID）
                    int totalWords = chunksA.stream().mapToInt(d -> Objects.requireNonNull(d.getText()).length()).sum()
                            + chunksB.stream().mapToInt(d -> Objects.requireNonNull(d.getText()).length()).sum();
                    String uploadNameA = uploadOriginalFileName(resourceA);
                    String uploadNameB = uploadOriginalFileName(resourceB);
                    saveToDatabase(idA, idB, startTime, totalWords, globalScore, resultCollector, uploadNameA,
                            uploadNameB, createBy, segmentRows, globalScore * 100.0, allPairs.size());
                    sink.next(StreamEventDTO.of(traceId, "INFO", "✓ 对比结果已保存到数据库"));

                    sink.next(StreamEventDTO.of(traceId, "DONE", "对比流程结束"));
                    sink.complete();

                } catch (Exception e) {
                    log.error("流式处理发生异常 traceId={}", traceId, e);
                    sink.error(e);
                }
            }, docCompareStreamExecutor);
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
                        maxScore));
            }
        }
        return pairs;
    }

    /**
     * [新增] 组装数据并调用 LogService 落库
     */
    private void saveToDatabase(String idA, String idB, long startTime, int totalWords, double vectorScore,
            List<AiComparisonResultDTO> aiResults, String uploadFileNameA, String uploadFileNameB,
            String createBy,
            List<DocCompareResponseVO.SegmentAnalysis> reportSegments,
            double globalVectorSimilarityPercent,
            int totalSimilarSegments) {
        DocCompareSaveDTO saveDTO = new DocCompareSaveDTO();
        saveDTO.setBaseDocId(idA);
        saveDTO.setCompareDocId(idB);
        if (StringUtils.hasText(createBy)) {
            saveDTO.setCreateBy(createBy.trim());
        }
        saveDTO.setBaseFileName(uploadFileNameA);
        saveDTO.setCompareFileName(uploadFileNameB);
        saveDTO.setProcessTimeMs((int) (System.currentTimeMillis() - startTime));
        saveDTO.setTotalWords(totalWords);

        // 估算 Token (粗略算法：1汉字 ≈ 1.5 token)
        saveDTO.setTokenUsage((int) (totalWords * 1.5));

        // 计算最终相似度：结合向量分数(40%) + AI分数(60%)
        // 如果 AI 没结果，就只用向量分数
        double finalScore = vectorScore;
        String riskLevel = "LOW";
        String summary = "向量检测相似度较高，无明显 AI 风险点。";

        if (!aiResults.isEmpty()) {
            // 计算 AI 平均分
            double avgAiScore = aiResults.stream()
                    .mapToInt(AiComparisonResultDTO::getSimilarityScore)
                    .average().orElse(0);

            // 综合评分公式
            finalScore = (vectorScore * 0.4) + ((avgAiScore / 100.0) * 0.6);

            // 判断风险 (如果有任何一个片段低于 60 分，视为 HIGH)
            boolean hasHighRisk = aiResults.stream().anyMatch(r -> r.getSimilarityScore() < 60);
            riskLevel = hasHighRisk ? "HIGH" : (finalScore < 0.8 ? "MEDIUM" : "LOW");

            // 生成摘要：提取前 3 个主要差异点
            summary = aiResults.stream()
                    .filter(r -> r.getSimilarityScore() < 80)
                    .limit(3)
                    .map(AiComparisonResultDTO::getConclusion)
                    .collect(Collectors.joining("; "));

            if (summary.isEmpty()) {
                summary = "文档内容高度一致，未发现显著差异。";
            }
        }

        saveDTO.setSimilarity(BigDecimal.valueOf(finalScore));
        saveDTO.setRiskLevel(riskLevel);
        saveDTO.setResultSummary(TextUtils.limitText(summary, 500)); // 防止字段溢出

        DocCompareLog saved = docCompareLogService.saveCompareResult(saveDTO);
        if (saved == null || saved.getId() == null) {
            log.error("对比结果落库失败，跳过 PDF: idA={}, idB={}", idA, idB);
            return;
        }
        log.info("对比结果已自动落库: id={}, idA={}, idB={}, risk={}, fileA={}, fileB={}", saved.getId(), idA, idB,
                riskLevel, uploadFileNameA, uploadFileNameB);

        List<DocCompareResponseVO.SegmentAnalysis> segs =
                reportSegments != null ? reportSegments : List.of();
        try {
            byte[] pdf = compareReportPdfService.buildPdf(saved, segs, globalVectorSimilarityPercent,
                    totalSimilarSegments);
            String objectKey = minioService.uploadCompareReportPdf(saved.getId(), pdf);
            docCompareLogService.updateReportPdfObject(saved.getId(), objectKey);
            log.info("对比报告 PDF 已上传 logId={} object={}", saved.getId(), objectKey);
        } catch (Exception e) {
            log.warn("对比报告 PDF 生成或上传失败 logId={}", saved.getId(), e);
        }
    }

    /** 流式接口里 ByteArrayResource 会重写 getFilename，用于仪表盘文件名快照 */
    private static String uploadOriginalFileName(Resource resource) {
        if (resource == null) {
            return null;
        }
        try {
            String n = resource.getFilename();
            return StringUtils.hasText(n) ? n.trim() : null;
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * [修改] streamBatchAnalyze 方法签名，增加了 resultCollector 用于收集数据
     */
    private void streamBatchAnalyze(String traceId, List<SegmentPair> allPairs,
            FluxSink<StreamEventDTO> sink,
            List<AiComparisonResultDTO> resultCollector,
            List<DocCompareResponseVO.SegmentAnalysis> segmentCollector) {
        int totalSize = allPairs.size();

        for (int i = 0; i < totalSize; i += BATCH_SIZE) {
            // ... (保持原有的分批逻辑不变) ...
            int currentBatch = (i / BATCH_SIZE) + 1;
            int end = Math.min(i + BATCH_SIZE, totalSize);
            List<SegmentPair> batchPairs = allPairs.subList(i, end);

            try {
                // 通知前端
                sink.next(StreamEventDTO.of(traceId, "INFO",
                        String.format("正在 AI 分析 %d/%d...", currentBatch, (totalSize + BATCH_SIZE - 1) / BATCH_SIZE)));

                List<AiComparisonResultDTO> batchResults = callAiForBatch(batchPairs);

                if (batchResults != null) {
                    // [新增] 收集结果用于落库
                    resultCollector.addAll(batchResults);

                    // 推送给前端展示
                    for (AiComparisonResultDTO aiRes : batchResults) {
                        int localIndex = aiRes.getIndex() - 1;
                        if (localIndex >= 0 && localIndex < batchPairs.size()) {
                            SegmentPair pair = batchPairs.get(localIndex);
                            DocCompareResponseVO.SegmentAnalysis analysisVO = DocCompareResponseVO.SegmentAnalysis
                                    .builder()
                                    .id(i + localIndex + 1)
                                    .vectorScore(pair.vectorScore() * 100)
                                    .aiScore(aiRes.getSimilarityScore())
                                    .textA(TextUtils.limitText(pair.textA(), 200))
                                    .textB(TextUtils.limitText(pair.textB(), 200))
                                    .analysis(aiRes.getAnalysis())
                                    .conclusion(aiRes.getConclusion())
                                    .riskLevel(aiRes.getSimilarityScore() < 60 ? "HIGH_RISK" : "NORMAL")
                                    .build();

                            segmentCollector.add(analysisVO);
                            sink.next(StreamEventDTO.of(traceId, "DETAIL", analysisVO));
                        }
                    }
                }
            } catch (Exception e) {
                log.error("批次分析异常", e);
                // 不抛出，继续跑下一批
            }
        }
    }

    /**
     * 【同步专用】一次性返回所有 AI 分析结果
     */
    private List<DocCompareResponseVO.SegmentAnalysis> batchAnalyzeWithAi(List<SegmentPair> allPairs) {
        List<DocCompareResponseVO.SegmentAnalysis> finalResults = new ArrayList<>();
        int totalSize = allPairs.size();
        if (totalSize == 0)
            return finalResults;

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

        BeanOutputConverter<List<AiComparisonResultDTO>> converter = new BeanOutputConverter<>(
                new ParameterizedTypeReference<>() {
                });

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
                "format", converter.getFormat()));

        // 1. 获取原始字符串（带重试）
        String rawContent = withRetry("chat_call", () -> chatClientBuilder.build().prompt(prompt).call().content());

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
        if (docs.isEmpty())
            return new ArrayList<>();

        List<float[]> allEmbeddings = new ArrayList<>();
        List<String> allTexts = docs.stream().map(Document::getText).toList();
        int total = allTexts.size();

        for (int i = 0; i < total; i += EMBED_BATCH_SIZE) {
            int end = Math.min(i + EMBED_BATCH_SIZE, total);
            List<String> batchTexts = allTexts.subList(i, end);

            try {
                // 发送小批次请求（带重试）
                List<float[]> batchEmbeddings = withRetry("embedding_batch", () -> embeddingModel.embed(batchTexts));
                allEmbeddings.addAll(batchEmbeddings);
            } catch (Exception e) {
                log.error("向量化批次 [{} - {}] 失败: {}", i, end, e.getMessage());
                throw new RuntimeException("向量化服务连接失败，请检查网络或 Token 余额", e);
            }
        }
        return allEmbeddings;
    }

    /**
     * 【容错】配置一个"宽容"的 ObjectMapper 来解析不规范的 JSON
     */
    private List<AiComparisonResultDTO> parseJsonLeniently(String raw) throws Exception {
        String jsonString = extractJsonArray(raw);
        ObjectMapper lenientMapper = JsonMapper.builder()
                .enable(JsonReadFeature.ALLOW_UNQUOTED_FIELD_NAMES) // 允许无引号字段
                .enable(JsonReadFeature.ALLOW_SINGLE_QUOTES) // 允许单引号
                .enable(JsonReadFeature.ALLOW_JAVA_COMMENTS) // 允许注释
                .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false)
                .build();

        return lenientMapper.readValue(jsonString, new TypeReference<List<AiComparisonResultDTO>>() {
        });
    }

    /**
     * 提取字符串中第一个 [ 和最后一个 ] 之间的内容
     */
    private String extractJsonArray(String raw) {
        if (raw == null)
            return "[]";
        int start = raw.indexOf("[");
        int end = raw.lastIndexOf("]");
        if (start == -1 || end == -1 || start > end) {
            return raw.replace("```json", "").replace("```", "").trim();
        }
        return raw.substring(start, end + 1);
    }

    /**
     * 通用重试工具：针对网络抖动（Socket/IO）做有限重试 + 指数退避
     */
    private <T> T withRetry(String name, Supplier<T> action) {
        int attempts = 0;
        long backoffMs = 500;
        while (true) {
            try {
                return action.get();
            } catch (Exception ex) {
                attempts++;
                if (!isRetryable(ex) || attempts >= 3) {
                    throw ex;
                }
                log.warn("{} 调用失败，第{}次重试，原因: {}", name, attempts, ex.getMessage());
                try {
                    Thread.sleep(backoffMs);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    throw new RuntimeException("重试被中断", ie);
                }
                backoffMs = Math.min(backoffMs * 2, 4000);
            }
        }
    }

    /**
     * 判断异常是否可重试（网络重置/IO）
     */
    private boolean isRetryable(Throwable ex) {
        Throwable cur = ex;
        while (cur != null) {
            if (cur instanceof SocketException || cur instanceof IOException) {
                return true;
            }
            cur = cur.getCause();
        }
        return false;
    }

    /**
     * 【业务逻辑】计算文件 Hash 并匹配数据库或生成临时 ID
     * 
     * @param file 上传的文件
     * @return 匹配到的真实 ID 或者生成的临时 ID
     */
    public String matchIdOrGenTemp(org.springframework.web.multipart.MultipartFile file) throws IOException {
        // 计算 MD5
        String fileHash = DigestUtils.md5DigestAsHex(file.getInputStream());

        // 调用 docCompareLogService 查重
        String realId = docCompareLogService.findExistingFileId(fileHash);

        if (realId != null) {
            log.info("文件命中数据库: hash={}, id={}", fileHash, realId);
            return realId; // 命中数据库
        } else {
            String tempId = "TEMP_" + UUID.randomUUID().toString().substring(0, 8);
            log.info("生成临时 ID: hash={}, tempId={}", fileHash, tempId);
            return tempId; // 没命中，生成临时ID
        }
    }
}
