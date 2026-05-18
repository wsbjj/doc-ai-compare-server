package fun.bujj.docaicompareserver;

import fun.bujj.docaicompareserver.model.dto.AiComparisonResultDTO;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.chat.prompt.PromptTemplate;
import org.springframework.ai.converter.BeanOutputConverter;
import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.model.chat.client.autoconfigure.ChatClientAutoConfiguration;
import org.springframework.ai.model.openai.autoconfigure.OpenAiChatAutoConfiguration;
import org.springframework.ai.model.openai.autoconfigure.OpenAiEmbeddingAutoConfiguration;
import org.springframework.ai.model.tool.autoconfigure.ToolCallingAutoConfiguration;
import org.springframework.ai.reader.tika.TikaDocumentReader;
import org.springframework.ai.transformer.splitter.TokenTextSplitter;
import org.springframework.ai.retry.autoconfigure.SpringAiRetryAutoConfiguration;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.core.io.FileSystemResource;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

@SpringBootTest(classes = DocCompareBusinessTest.AiOnlyTestConfiguration.class)
public class DocCompareBusinessTest {

    @TestConfiguration
    @ImportAutoConfiguration({
            SpringAiRetryAutoConfiguration.class,
            ToolCallingAutoConfiguration.class,
            OpenAiChatAutoConfiguration.class,
            OpenAiEmbeddingAutoConfiguration.class,
            ChatClientAutoConfiguration.class
    })
    static class AiOnlyTestConfiguration {
    }

    @Autowired
    private EmbeddingModel embeddingModel;

    @Autowired
    private ChatClient.Builder chatClientBuilder;

    // 1. 向量相似度阈值：超过此值说明“字面/结构”很像
    private static final double SIMILARITY_THRESHOLD = 0.78;

    private static final String PATH_A = "src/test/java/fun/bujj/docaicompareserver/项目申报书A.doc";
    private static final String PATH_B = "src/test/java/fun/bujj/docaicompareserver/项目申报书B.doc";

    @Test
    public void processFullDocumentComparison() {
        System.out.println("========== 基于[向量召回 + AI语义打分]的文档对比流程 ==========");

        // --- 步骤 1: 读取与分片 ---
        List<Document> chunksA = loadAndSplit(PATH_A);
        List<Document> chunksB = loadAndSplit(PATH_B);
        System.out.printf(">>> 1. 分片完成. A: %d 段, B: %d 段\n", chunksA.size(), chunksB.size());

        // --- 步骤 2: 向量化 ---
        List<float[]> vectorsA = embedDocuments(chunksA);
        List<float[]> vectorsB = embedDocuments(chunksB);
        System.out.println(">>> 2. 向量化完成.");

        // --- 步骤 3: 向量检索 (寻找高相似度片段) ---
        List<SegmentPair> highSimPairs = new ArrayList<>();

        for (int i = 0; i < chunksA.size(); i++) {
            float[] vA = vectorsA.get(i);
            double maxScore = -1;
            int bestMatchIndex = -1;

            // 暴力检索：A的每一段去B里找最像的
            for (int j = 0; j < chunksB.size(); j++) {
                double score = cosineSimilarity(vA, vectorsB.get(j));
                if (score > maxScore) {
                    maxScore = score;
                    bestMatchIndex = j;
                }
            }

            // 超过阈值则记录
            if (maxScore >= SIMILARITY_THRESHOLD) {
                highSimPairs.add(new SegmentPair(
                        chunksA.get(i).getText(),
                        chunksB.get(bestMatchIndex).getText(),
                        maxScore
                ));
            }
        }

        // --- 步骤 4: [已修改] 仅排序，不截断，全部保留 ---
        List<SegmentPair> sortedPairs = highSimPairs.stream()
                .sorted(Comparator.comparingDouble(SegmentPair::score).reversed())
                // .limit(MAX_AI_ANALYSIS_COUNT) // <--- 已移除此行
                .toList();

        System.out.printf(">>> 3. 向量筛选完成. 共发现 %d 处高度相似，将【全部】发送给 AI 进行深度语义打分.\n",
                sortedPairs.size());

        // --- 步骤 5: AI 深度分析 (结构化输出) ---
        if (sortedPairs.isEmpty()) {
            System.out.println("未检测到相似片段，无需 AI 介入。");
        } else {
            analyzeWithAiScore(sortedPairs);
        }
    }

    /**
     * 核心融合方法：[分批] 请求 AI 对相似片段进行打分和分析
     * 修改点：增加分批处理逻辑（每5个一组），防止 Token 溢出导致 JSON 解析失败
     */
    private void analyzeWithAiScore(List<SegmentPair> allPairs) {
        int batchSize = 5;
        int totalSize = allPairs.size();
        System.out.printf("\n>>> 准备进行 AI 深度语义打分，共 %d 组数据，将分为 %d 批次执行 (每批 %d 组)...\n",
                totalSize, (int) Math.ceil((double) totalSize / batchSize), batchSize);

        System.out.println("\n################################################");
        System.out.println("              智能对比分析报告                  ");
        System.out.println("################################################");

        // --- 分批循环 ---
        for (int i = 0; i < totalSize; i += batchSize) {
            int end = Math.min(i + batchSize, totalSize);
            // 截取当前批次
            List<SegmentPair> batchPairs = allPairs.subList(i, end);
            int currentBatchIndex = (i / batchSize) + 1;

            System.out.printf("\n>>> 正在处理第 %d 批次 (索引 %d - %d) ...\n", currentBatchIndex, i, end - 1);

            try {
                // 处理单个批次
                processSingleBatch(batchPairs, i);
            } catch (Exception e) {
                System.err.printf("❌ 第 %d 批次 AI 分析失败: %s\n", currentBatchIndex, e.getMessage());
                // 生产环境建议记录日志，这里打印错误但不中断后续批次
            }
        }

        System.out.println("\n################################################");
        System.out.println("              所有批次处理完毕                  ");
        System.out.println("################################################");
    }

    /**
     * 内部辅助方法：处理单个批次的 AI 请求
     * @param batchPairs 当前批次的片段列表
     * @param globalOffset 全局起始索引（用于修正最终显示的序号）
     */
    private void processSingleBatch(List<SegmentPair> batchPairs, int globalOffset) {
        // 1. 构造上下文内容
        StringBuilder contextBuilder = new StringBuilder();
        for (int k = 0; k < batchPairs.size(); k++) {
            SegmentPair pair = batchPairs.get(k);
            // 注意：这里传给 AI 的序号是 1,2,3,4,5 (批次内序号)，后续打印时再修正为全局序号
            contextBuilder.append(String.format("""
            --- 第 %d 组片段 (向量相似度: %.4f) ---
            【片段A】: %s
            【片段B】: %s
            
            """, k + 1, pair.score(), limitText(pair.textA(), 300), limitText(pair.textB(), 300)));
        }

        // 2. 定义输出解析器
        BeanOutputConverter<List<AiComparisonResultDTO>> converter =
                new BeanOutputConverter<>(new ParameterizedTypeReference<List<AiComparisonResultDTO>>() {});

        // 3. 编写 Prompt
        String promptText = """
        你是一个专业的文档审核专家。系统通过向量检索发现了以下 %d 组高度相似的文本片段。
        请逐一分析这些片段，并以 JSON 数组格式返回结果。
        
        对于每一组，请给出一个【语义一致性分数】(0-100)：
        - 100分：完全一致，或者是无意义的格式差异。
        - 80-99分：轻微措辞调整，核心意思不变。
        - 60-79分：增加了补充说明或限定条件，但大方向一致。
        - 0-59分：**关键数值、主体、责任归属或逻辑发生重大变化**（即使文字看起来很像，意思变了也要打低分）。
        
        请严格只输出 JSON，不要包含 Markdown 标记。
        
        待分析内容：
        {context}
        
        {format}
        """;

        // 4. 组装 Prompt
        PromptTemplate template = new PromptTemplate(promptText);
        Prompt prompt = template.create(Map.of(
                "context", contextBuilder.toString(),
                "format", converter.getFormat()
        ));

        // 5. 调用并解析
        List<AiComparisonResultDTO> results = converter.convert(
                chatClientBuilder.build().prompt(prompt).call().content()
        );

        // 6. 打印结果 (修正序号)
        if (results != null) {
            for (AiComparisonResultDTO res : results) {
                // 计算全局真实序号 (全局偏移量 + AI返回的批次内序号)
                // AI 返回的 index 是 1-based (1,2,3,4,5)
                // globalOffset 是 0, 5, 10...
                int globalIndex = globalOffset + res.getIndex();

                // 获取原始数据用于展示向量分
                // 批次内索引 = AI返回索引 - 1
                int batchLocalIndex = res.getIndex() - 1;
                SegmentPair originalPair = (batchLocalIndex >= 0 && batchLocalIndex < batchPairs.size())
                        ? batchPairs.get(batchLocalIndex)
                        : null;
                double vectorScore = originalPair != null ? originalPair.score() * 100 : 0.0;

                System.out.printf("\n=== 第 %d 组片段分析 ===\n", globalIndex);
                System.out.printf("【向量相似度】: %.2f%% (字面相似)\n", vectorScore);
                System.out.printf("【AI 语义分】: %d / 100 %s (逻辑一致性)\n",
                        res.getSimilarityScore(),
                        res.getSimilarityScore() < 60 ? "⚠️ [警惕语义突变]" : "✅ [语义一致]");
                System.out.println("【核心差异】: " + res.getAnalysis());
                System.out.println("【性质判断】: " + res.getConclusion());
            }
        }
    }

    /**
     * 向量检索的临时结果
     */
    record SegmentPair(String textA, String textB, double score) {}

    // ================= 辅助工具方法 =================

    private List<Document> loadAndSplit(String path) {
        FileSystemResource resource = new FileSystemResource(path);
        if (!resource.exists()) throw new RuntimeException("文件不存在: " + path);
        TikaDocumentReader reader = new TikaDocumentReader(resource);
        TokenTextSplitter splitter = new TokenTextSplitter(500, 300, 10, 5000, true);
        return splitter.apply(reader.get());
    }

    private List<float[]> embedDocuments(List<Document> docs) {
        return embeddingModel.embed(docs.stream().map(Document::getText).toList());
    }

    private double cosineSimilarity(float[] v1, float[] v2) {
        if (v1.length != v2.length) return 0.0;
        double dot = 0.0, n1 = 0.0, n2 = 0.0;
        for (int i = 0; i < v1.length; i++) {
            dot += v1[i] * v2[i];
            n1 += Math.pow(v1[i], 2);
            n2 += Math.pow(v2[i], 2);
        }
        return (n1 == 0 || n2 == 0) ? 0.0 : dot / (Math.sqrt(n1) * Math.sqrt(n2));
    }

    private String limitText(String text, int limit) {
        if (text == null) return "";
        String clean = text.replaceAll("\\s+", " ");
        return clean.length() > limit ? clean.substring(0, limit) + "..." : clean;
    }
}
