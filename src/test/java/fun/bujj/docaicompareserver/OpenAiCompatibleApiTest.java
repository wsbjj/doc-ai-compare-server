package fun.bujj.docaicompareserver;

import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest
public class OpenAiCompatibleApiTest {

    @Autowired
    private EmbeddingModel embeddingModel; // 自动注入向量模型 (BGE-M3)

    @Autowired
    private ChatClient.Builder chatClientBuilder; // 自动注入 ChatClient 构建器

    @Test
    public void testOpenAiCompatibleApiIntegration() {
        // 0. 准备工作：构建 ChatClient 实例
        ChatClient chatClient = chatClientBuilder.build();

        String text1 = "项目申报书A：本项目旨在研发基于AI的医疗诊断系统。";
        String text2 = "项目申报书B：本项目计划开发一种人工智能辅助看病平台。";

        // ==========================================
        // 第一部分：向量相似度对比 (Embedding)
        // ==========================================
        System.out.println(">>> 1. 正在调用 OpenAI 兼容 API 生成向量...");

        float[] vector1 = embeddingModel.embed(text1);
        float[] vector2 = embeddingModel.embed(text2);

        System.out.println("向量维度: " + vector1.length);
        System.out.printf("【向量相似度计算结果】: %.4f\n", cosineSimilarity(vector1, vector2));


        // ==========================================
        // 第二部分：大模型语义分析 (Chat / LLM)
        // ==========================================
        System.out.println("\n>>> 2. 正在调用 OpenAI 兼容 API 模型进行分析...");

        String prompt = "请比较这两句话的区别，简要概括核心差异：" + text1 + " 和 " + text2;

        // 发起调用
        String response = chatClient.prompt(prompt).call().content();

        System.out.println(">>> 【AI 模型分析报告】：");
        System.out.println(response);
    }

    // --- 辅助方法：计算余弦相似度 (支持 float[]) ---
    private double cosineSimilarity(float[] v1, float[] v2) {
        if (v1.length != v2.length) {
            throw new IllegalArgumentException("向量维度不一致");
        }

        double dotProduct = 0.0;
        double normA = 0.0;
        double normB = 0.0;

        for (int i = 0; i < v1.length; i++) {
            dotProduct += v1[i] * v2[i];
            normA += Math.pow(v1[i], 2);
            normB += Math.pow(v2[i], 2);
        }

        if (normA == 0 || normB == 0) return 0.0;

        return dotProduct / (Math.sqrt(normA) * Math.sqrt(normB));
    }
}
