package fun.bujj.docaicompareserver.common.utils;

import org.springframework.ai.document.Document;
import org.springframework.ai.reader.tika.TikaDocumentReader;
import org.springframework.ai.transformer.splitter.TokenTextSplitter;
import org.springframework.core.io.Resource;

import java.util.List;

/**
 * 文档加载与分片工具类
 */
public class DocumentLoaderUtils {

    private DocumentLoaderUtils() {}

    // 定义分片参数常量，方便统一修改
    private static final int CHUNK_SIZE = 500;
    private static final int MIN_CHUNK_SIZE_CHARS = 300;
    private static final int MIN_CHUNK_LENGTH_TO_EMBED = 10;
    private static final int MAX_NUM_CHUNKS = 5000;
    private static final boolean KEEP_SEPARATOR = true;

    /**
     * 加载资源并进行 Token 分片
     */
    public static List<Document> loadAndSplit(Resource resource) {
        if (resource == null) throw new IllegalArgumentException("Resource cannot be null");

        // 1. 读取
        TikaDocumentReader reader = new TikaDocumentReader(resource);
        List<Document> rawDocs = reader.get();

        // 2. 分片
        TokenTextSplitter splitter = new TokenTextSplitter(
                CHUNK_SIZE,
                MIN_CHUNK_SIZE_CHARS,
                MIN_CHUNK_LENGTH_TO_EMBED,
                MAX_NUM_CHUNKS,
                KEEP_SEPARATOR
        );

        return splitter.apply(rawDocs);
    }
}
