package fun.bujj.docaicompareserver;

import org.junit.jupiter.api.Test;
import org.springframework.ai.document.Document;
import org.springframework.ai.reader.tika.TikaDocumentReader;
import org.springframework.ai.transformer.splitter.TokenTextSplitter;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;

import java.util.List;

public class DocumentReadTest {

    // 建议使用相对路径，或者确保绝对路径无误
    private static final String FILE_PATH = "src/test/java/fun/bujj/docaicompareserver/项目申报书A.doc";

    @Test
    public void testReadAndSplitDocFile() {
        System.out.println(">>> 1. 开始读取原始文件: " + FILE_PATH);
        Resource resource = new FileSystemResource(FILE_PATH);
        if (!resource.exists()) {
            throw new RuntimeException("文件不存在: " + FILE_PATH);
        }

        // --- 阶段一：读取 (读取整本) ---
        TikaDocumentReader reader = new TikaDocumentReader(resource);
        List<Document> rawDocuments = reader.get();
        System.out.println(">>> 原始文档读取完毕，原文档被识别为: " + rawDocuments.size() + " 个大对象");


        // --- 阶段二：切片 (Splitter) ---
        // 配置切分器：
        // defaultChunkSize: 800 (每个片段约 800 tokens，适合大多数 LLM)
        // minChunkSizeChars: 350 (最小字符数，防止切出太碎的句子)
        // minChunkLengthToEmbed: 5 (太短的不做向量化)
        // -1, -1, -1 表示使用默认配置 (通常默认是 chunk size 800)

        // 这里演示自定义配置：每片 500 tokens，重叠 100 tokens (重叠是为了保持上下文连贯性)
        TokenTextSplitter splitter = new TokenTextSplitter(500, 500, 5, 10000, true);

        System.out.println(">>> 2. 开始执行文档切片...");
        List<Document> splitDocuments = splitter.apply(rawDocuments);


        // --- 阶段三：分页输出结果 ---
        System.out.println(">>> 切片完成！共切分为: " + splitDocuments.size() + " 个片段 (Chunk)");
        System.out.println("==================================================");

        // 模拟分页展示，只打印前 3 页 和 最后一页，避免控制台刷屏
        for (int i = 0; i < splitDocuments.size(); i++) {
            Document doc = splitDocuments.get(i);
            String text = doc.getText();
            System.out.printf("【片段 %d / %d】 (长度: %d 字符)\n", (i + 1), splitDocuments.size(), text.length());
            System.out.println(text); // 打印全部内容，或者 text.substring(...)
            System.out.println("--------------------------------------------------");

        }
    }
}