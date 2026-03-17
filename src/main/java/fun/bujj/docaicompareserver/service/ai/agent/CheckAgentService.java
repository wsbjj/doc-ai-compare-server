package fun.bujj.docaicompareserver.service.ai.agent;

import fun.bujj.docaicompareserver.model.dto.PaperAgentOutputsDTO;
import fun.bujj.docaicompareserver.service.ai.rag.PaperSplitter;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * 论文多角度质检 Agent 编排：查重、逻辑、规范三路并行，结果汇总给主控。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CheckAgentService {

    private final ChatClient.Builder chatClientBuilder;
    private final VectorStore vectorStore;
    private final PaperSplitter paperSplitter;

    /** 查重：单次向量检索取回的相似文档数（仅 1 次 embedding，降低 RPM） */
    private static final int PLAGIARISM_TOP_K = 15;
    /** 合并为单查询的最大字符数 */
    private static final int PLAGIARISM_QUERY_MAX_CHARS = 2500;

    private static final String SYSTEM_PLAGIARISM =
            "你是论文查重专家。根据「待检论文片段」与「知识库/已有文献中的相似片段」上下文，判断是否存在抄袭或过度借鉴。"
                    + "输出：1) 是否存在问题及程度（无/轻度/中度/重度）；2) 具体相似片段位置或描述；3) 改进建议。语言简洁、条理清晰。";

    private static final String SYSTEM_LOGIC =
            "你是学术逻辑与结构专家。针对给定论文全文，从逻辑与结构维度评估：论点是否清晰、论证是否充分、段落衔接是否合理、有无逻辑漏洞或重复。"
                    + "输出：1) 总体评价与得分（0-100）；2) 具体问题列表（含位置或章节）；3) 改进建议。语言简洁、条理清晰。";

    private static final String SYSTEM_COMPLIANCE =
            "你是学术规范与格式专家。针对给定论文全文，从规范与格式维度评估：引用格式、参考文献、标题层级、图表标注、学术用语等是否符合规范。"
                    + "输出：1) 总体评价与得分（0-100）；2) 具体不规范项列表；3) 改进建议。语言简洁、条理清晰。";

    /**
     * 查重 Agent：用合并后的论文片段做 1 次向量检索取相似内容，再调用大模型（仅 1 次 embedding，降低 RPM）
     */
    public String checkPlagiarism(String minioObjectName) {
        try {
            List<Document> chunks = paperSplitter.splitByParagraphs(minioObjectName);
            if (chunks.isEmpty()) return "无法解析论文内容，跳过查重。";

            // 合并前几段为单查询，仅 1 次向量化 + 1 次检索
            StringBuilder queryText = new StringBuilder();
            for (Document chunk : chunks) {
                String text = chunk.getText();
                if (text != null && !text.isBlank()) {
                    if (queryText.length() + text.length() > PLAGIARISM_QUERY_MAX_CHARS) {
                        queryText.append(text, 0, Math.max(0, PLAGIARISM_QUERY_MAX_CHARS - queryText.length()));
                        break;
                    }
                    queryText.append(text).append("\n\n");
                }
            }
            String mergedQuery = queryText.toString().trim();
            if (mergedQuery.isEmpty()) return "无法解析论文内容，跳过查重。";

            List<Document> similar = vectorStore.similaritySearch(
                    SearchRequest.builder()
                            .query(mergedQuery)
                            .topK(PLAGIARISM_TOP_K)
                            .similarityThreshold(0.3)
                            .build());

            StringBuilder context = new StringBuilder();
            context.append("【待检论文片段（摘要）】\n").append(mergedQuery).append("\n\n");
            if (similar != null && !similar.isEmpty()) {
                context.append("【知识库相似内容】\n");
                for (Document d : similar) {
                    if (d.getText() != null) context.append(d.getText()).append("\n---\n");
                }
            }

            String userMessage = "请基于以下「待检片段」与「知识库相似内容」做查重分析：\n\n" + context;
            return chatClientBuilder.defaultSystem(SYSTEM_PLAGIARISM)
                    .build()
                    .prompt()
                    .user(userMessage)
                    .call()
                    .content();
        } catch (Exception e) {
            log.error("查重 Agent 失败", e);
            return "查重分析异常: " + e.getMessage();
        }
    }

    /**
     * 逻辑 Agent：对全文做逻辑与结构评估
     */
    public String checkLogic(String fullText) {
        if (fullText == null || fullText.isBlank()) return "无正文内容，跳过逻辑检查。";
        String userMessage = "请对以下论文全文进行逻辑与结构质检：\n\n" + truncateForPrompt(fullText);
        try {
            return chatClientBuilder.defaultSystem(SYSTEM_LOGIC)
                    .build()
                    .prompt()
                    .user(userMessage)
                    .call()
                    .content();
        } catch (Exception e) {
            log.error("逻辑 Agent 失败", e);
            return "逻辑分析异常: " + e.getMessage();
        }
    }

    /**
     * 规范 Agent：对全文做规范与格式评估
     */
    public String checkCompliance(String fullText) {
        if (fullText == null || fullText.isBlank()) return "无正文内容，跳过规范检查。";
        String userMessage = "请对以下论文全文进行规范与格式质检：\n\n" + truncateForPrompt(fullText);
        try {
            return chatClientBuilder.defaultSystem(SYSTEM_COMPLIANCE)
                    .build()
                    .prompt()
                    .user(userMessage)
                    .call()
                    .content();
        } catch (Exception e) {
            log.error("规范 Agent 失败", e);
            return "规范分析异常: " + e.getMessage();
        }
    }

    /**
     * 并行执行三个 Agent，返回原始输出供主控汇总
     */
    public PaperAgentOutputsDTO runAll(String minioObjectName) throws Exception {
        String fullText = paperSplitter.extractFullText(minioObjectName);

        CompletableFuture<String> plagiarismFuture = CompletableFuture.supplyAsync(() -> checkPlagiarism(minioObjectName));
        CompletableFuture<String> logicFuture = CompletableFuture.supplyAsync(() -> checkLogic(fullText));
        CompletableFuture<String> complianceFuture = CompletableFuture.supplyAsync(() -> checkCompliance(fullText));

        CompletableFuture.allOf(plagiarismFuture, logicFuture, complianceFuture).join();

        return PaperAgentOutputsDTO.builder()
                .plagiarismResult(plagiarismFuture.get())
                .logicResult(logicFuture.get())
                .complianceResult(complianceFuture.get())
                .build();
    }

    private static String truncateForPrompt(String text) {
        int max = 25_000;
        if (text.length() <= max) return text;
        return text.substring(0, max) + "\n\n[全文过长，已截断]";
    }
}
