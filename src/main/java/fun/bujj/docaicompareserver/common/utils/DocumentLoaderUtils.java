package fun.bujj.docaicompareserver.common.utils;

import org.springframework.ai.document.Document;
import org.springframework.ai.reader.tika.TikaDocumentReader;
import org.springframework.core.io.Resource;

import java.util.List;

/**
 * 文档加载与分片工具类
 *
 * <p>
 * 使用 {@link SemanticTextSplitter} 进行语义化切分（含滑动窗口重叠），
 * 替代原来的固定 Token 切分，避免切断语义上下文。
 *
 * <p>
 * 切分参数：
 * <ul>
 * <li>目标 chunk 大小：400 字符</li>
 * <li>重叠窗口：60 字符（约 15%）</li>
 * <li>最小有效 chunk：10 字符</li>
 * </ul>
 */
public class DocumentLoaderUtils {

    private DocumentLoaderUtils() {
    }

    /** 目标 chunk 大小（字符数） */
    private static final int CHUNK_SIZE = 400;

    /** 重叠窗口大小（字符数，约 15%） */
    private static final int OVERLAP_CHARS = 60;

    /** 最小有效 chunk 长度 */
    private static final int MIN_CHUNK_LENGTH = 10;

    /** 语义切分器（单例，线程安全） */
    private static final SemanticTextSplitter SPLITTER = new SemanticTextSplitter(CHUNK_SIZE, OVERLAP_CHARS,
            MIN_CHUNK_LENGTH);

    /**
     * 加载资源并进行语义分片（含滑动窗口重叠）
     *
     * @param resource 文档资源（PDF、Word、TXT 等，由 Tika 解析）
     * @return 切分后的 Document 列表
     */
    public static List<Document> loadAndSplit(Resource resource) {
        if (resource == null)
            throw new IllegalArgumentException("Resource cannot be null");

        // 1. 用 Tika 读取原始文档内容
        TikaDocumentReader reader = new TikaDocumentReader(resource);
        List<Document> rawDocs = reader.get();

        // 2. 语义切分（按段落/标题边界，含重叠窗口）
        return SPLITTER.apply(rawDocs);
    }
}
