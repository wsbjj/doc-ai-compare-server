package fun.bujj.docaicompareserver.service.ai.rag;

import fun.bujj.docaicompareserver.common.utils.SemanticTextSplitter;
import fun.bujj.docaicompareserver.service.MinioService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.document.Document;
import org.springframework.ai.reader.tika.TikaDocumentReader;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.stereotype.Component;

import java.io.InputStream;
import java.util.List;
import java.util.stream.Collectors;

/**
 * 论文切片器：从 MinIO 读取文件，Tika 解析后按段落语义切分。
 * 供查重/逻辑/规范 Agent 使用。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PaperSplitter {

    private final MinioService minioService;

    /** 按段落切分：目标约 600 字符，重叠 0，最小 50（段落级） */
    private static final SemanticTextSplitter PARAGRAPH_SPLITTER =
            new SemanticTextSplitter(600, 0, 50);

    /**
     * 根据 MinIO 对象路径读取文件并按段落切分
     *
     * @param minioObjectName MinIO 存储路径（paper_task.minio_url）
     * @return 切分后的 Document 列表
     */
    public List<Document> splitByParagraphs(String minioObjectName) throws Exception {
        try (InputStream is = minioService.getObjectStream(minioObjectName)) {
            byte[] bytes = is.readAllBytes();
            ByteArrayResource resource = new ByteArrayResource(bytes);
            TikaDocumentReader reader = new TikaDocumentReader(resource);
            List<Document> rawDocs = reader.get();
            if (rawDocs == null || rawDocs.isEmpty()) {
                log.warn("Tika 未解析出内容: {}", minioObjectName);
                return List.of();
            }
            List<Document> chunks = PARAGRAPH_SPLITTER.apply(rawDocs);
            log.info("论文切分完成: {} 段落", chunks.size());
            return chunks;
        }
    }

    /**
     * 返回全文（不切分），用于逻辑/规范 Agent 的完整上下文
     */
    public String extractFullText(String minioObjectName) throws Exception {
        List<Document> chunks = splitByParagraphs(minioObjectName);
        return chunks.stream()
                .map(Document::getText)
                .filter(t -> t != null && !t.isBlank())
                .collect(Collectors.joining("\n\n"));
    }
}
