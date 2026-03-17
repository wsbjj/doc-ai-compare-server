package fun.bujj.docaicompareserver.service.ai.rag;

import cn.hutool.core.io.FileUtil;
import cn.hutool.crypto.SecureUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import fun.bujj.docaicompareserver.common.utils.SemanticTextSplitter;
import fun.bujj.docaicompareserver.mapper.DocFileRecordMapper;
import fun.bujj.docaicompareserver.model.entity.DocFileRecord;
import fun.bujj.docaicompareserver.model.vo.FileSimilarityVO;
import fun.bujj.docaicompareserver.service.ai.tool.RerankService;
import io.minio.*;
import io.minio.http.Method;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.document.Document;
import org.springframework.ai.reader.tika.TikaDocumentReader;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.Filter;
import org.springframework.ai.vectorstore.filter.FilterExpressionTextParser;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class KnowledgeBaseService {

    private final VectorStore vectorStore;
    private final DocFileRecordMapper docFileRecordMapper;
    private final MinioClient minioClient;
    private final RerankService rerankService;
    private final HybridSearchService hybridSearchService;
    private final ParentDocumentStore parentDocumentStore;
    private final DocumentEnricher documentEnricher;

    @Value("${minio.bucket-name:doc-files}")
    private String bucketName;

    // ── 切分参数 ─────────────────────────────────────────────────────────────
    /** 子文档（用于向量检索）目标大小：约 300 字符 */
    private static final int CHILD_CHUNK_SIZE = 300;
    private static final int CHILD_OVERLAP = 45; // 15%
    private static final int CHILD_MIN_LENGTH = 10;

    /** 父文档（用于 LLM 上下文）目标大小：约 1200 字符 */
    private static final int PARENT_CHUNK_SIZE = 1200;
    private static final int PARENT_OVERLAP = 0; // 父文档不需要重叠
    private static final int PARENT_MIN_LENGTH = 50;

    private static final SemanticTextSplitter CHILD_SPLITTER = new SemanticTextSplitter(CHILD_CHUNK_SIZE, CHILD_OVERLAP,
            CHILD_MIN_LENGTH);

    private static final SemanticTextSplitter PARENT_SPLITTER = new SemanticTextSplitter(PARENT_CHUNK_SIZE,
            PARENT_OVERLAP, PARENT_MIN_LENGTH);

    /**
     * 【同步上传】完整流程：上传 -> 存 MinIO -> OCR 富化 -> 父子索引 -> 存记录
     *
     * <p>
     * 适合小文件或不含图片的文档。大文件建议使用异步接口 {@link #uploadDocumentAsync}。
     */
    @Transactional(rollbackFor = Exception.class)
    public String uploadDocument(MultipartFile file, String fileType) {
        try {
            // 1. 计算文件哈希 (MD5) 防止重复
            String fileHash = SecureUtil.md5(file.getInputStream());

            // 2. 查重
            DocFileRecord existRecord = docFileRecordMapper.selectOne(
                    new LambdaQueryWrapper<DocFileRecord>().eq(DocFileRecord::getFileHash, fileHash));
            if (existRecord != null) {
                log.info("文件秒传成功 (已存在): {}", file.getOriginalFilename());
                return existRecord.getId();
            }

            // 3. 生成 ID 和准备资源
            String docId = UUID.randomUUID().toString();
            String originalFilename = file.getOriginalFilename();
            byte[] fileBytes = file.getBytes();

            // 4. 上传原始文件到 MinIO
            String storagePath = uploadToMinio(fileBytes, originalFilename, docId, file.getContentType());

            // 5. 解析文档（含 OCR 富化）
            String enrichedText = enrichDocument(fileBytes, originalFilename, file.getContentType());

            // 6. 切分并建索
            indexDocument(docId, originalFilename, fileType, storagePath, enrichedText);

            // 7. 保存记录到主表（状态 READY）
            saveRecord(docId, originalFilename, fileType, fileHash, storagePath, "READY");

            log.info("文档处理完成: {}", originalFilename);
            return docId;

        } catch (Exception e) {
            log.error("文件处理失败", e);
            throw new RuntimeException("文件上传失败: " + e.getMessage());
        }
    }

    /**
     * 【异步上传】立即返回 docId，后台慢慢跑 OCR + 建索
     *
     * <p>
     * 适合大文件或含大量图片的 PDF。
     * 返回的 docId 对应记录状态为 {@code PROCESSING}，
     * 后台处理完成后更新为 {@code READY}。
     *
     * @return 文档 ID（可立即用于查询处理状态）
     */
    @Transactional(rollbackFor = Exception.class)
    public String uploadDocumentAsync(MultipartFile file, String fileType) {
        try {
            // 1. 计算文件哈希
            String fileHash = SecureUtil.md5(file.getInputStream());

            // 2. 查重
            DocFileRecord existRecord = docFileRecordMapper.selectOne(
                    new LambdaQueryWrapper<DocFileRecord>().eq(DocFileRecord::getFileHash, fileHash));
            if (existRecord != null) {
                log.info("文件秒传成功 (已存在): {}", file.getOriginalFilename());
                return existRecord.getId();
            }

            // 3. 生成 ID
            String docId = UUID.randomUUID().toString();
            String originalFilename = file.getOriginalFilename();
            byte[] fileBytes = file.getBytes();
            String contentType = file.getContentType();

            // 4. 立即上传到 MinIO
            String storagePath = uploadToMinio(fileBytes, originalFilename, docId, contentType);

            // 5. 先写一条 PROCESSING 记录，让前端知道已接收
            saveRecord(docId, originalFilename, fileType, fileHash, storagePath, "PROCESSING");

            // 6. 异步执行 OCR + 建索（不阻塞当前线程）
            processDocumentInBackground(docId, originalFilename, fileType, storagePath, fileBytes, contentType);

            log.info("异步上传已接收，后台处理中: docId={}", docId);
            return docId;

        } catch (Exception e) {
            log.error("异步上传失败", e);
            throw new RuntimeException("文件上传失败: " + e.getMessage());
        }
    }

    /**
     * 后台异步任务：OCR 富化 + 切分 + 建索
     *
     * <p>
     * 使用 Spring 的 {@code @Async}，在独立线程池中执行。
     * 处理完成后更新数据库记录状态为 READY 或 FAILED。
     */
    @Async
    public void processDocumentInBackground(String docId, String originalFilename, String fileType,
            String storagePath, byte[] fileBytes, String contentType) {
        try {
            log.info("开始后台处理: docId={}, file={}", docId, originalFilename);

            // 1. OCR 富化
            String enrichedText = enrichDocument(fileBytes, originalFilename, contentType);

            // 2. 切分并建索
            indexDocument(docId, originalFilename, fileType, storagePath, enrichedText);

            // 3. 更新状态为 READY
            DocFileRecord record = docFileRecordMapper.selectById(docId);
            if (record != null) {
                record.setStatus("READY");
                docFileRecordMapper.updateById(record);
            }

            log.info("后台处理完成: docId={}", docId);

        } catch (Exception e) {
            log.error("后台处理失败: docId={}", docId, e);
            // 更新状态为 FAILED
            try {
                DocFileRecord record = docFileRecordMapper.selectById(docId);
                if (record != null) {
                    record.setStatus("FAILED");
                    docFileRecordMapper.updateById(record);
                }
            } catch (Exception ex) {
                log.error("更新失败状态失败: docId={}", docId, ex);
            }
        }
    }

    /**
     * 文档富化：Tika 文字 + OCR 图片文字合并
     *
     * <p>
     * PDF 文件使用 {@link DocumentEnricher} 进行逐页 OCR；
     * 其他格式（Word、TXT）直接用 Tika 提取文字。
     */
    private String enrichDocument(byte[] fileBytes, String fileName, String contentType) {
        // PDF 文件：用 DocumentEnricher 进行逐页 OCR
        boolean isPdf = (contentType != null && contentType.contains("pdf"))
                || (fileName != null && fileName.toLowerCase().endsWith(".pdf"));

        if (isPdf) {
            String enriched = documentEnricher.enrichPdf(fileBytes);
            if (enriched != null && !enriched.isBlank()) {
                return enriched;
            }
            // OCR 富化失败，降级为 Tika
            log.warn("文件 {} PDF OCR 富化失败，降级为 Tika 提取", fileName);
        }

        // 非 PDF 或 OCR 失败：用 Tika 提取文字
        ByteArrayResource resource = new ByteArrayResource(fileBytes);
        TikaDocumentReader reader = new TikaDocumentReader(resource);
        List<Document> rawDocs = reader.get();
        return rawDocs.stream()
                .map(Document::getText)
                .filter(t -> t != null && !t.isBlank())
                .collect(Collectors.joining("\n\n"));
    }

    /**
     * 切分并建索：将富化文本切分为父子块，分别存入 Redis 和 pgvector
     */
    private void indexDocument(String docId, String originalFilename, String fileType,
            String storagePath, String enrichedText) {
        if (enrichedText == null || enrichedText.isBlank()) {
            log.warn("文档 {} 富化文本为空，跳过建索", originalFilename);
            return;
        }

        // 构造一个临时 Document 供切分器使用
        Document fullDoc = new Document(enrichedText);

        // 切分父文档（大块），存入 Redis
        List<Document> parentChunks = PARENT_SPLITTER.apply(List.of(fullDoc));
        List<String> parentTexts = parentChunks.stream()
                .map(Document::getText)
                .filter(t -> t != null && !t.isBlank())
                .collect(Collectors.toList());
        parentDocumentStore.saveParentChunks(docId, parentTexts);
        log.info("父文档已存入 Redis: {} 块", parentTexts.size());

        // 切分子文档（小块），存入 pgvector
        List<Document> childChunks = CHILD_SPLITTER.apply(List.of(fullDoc));
        for (int i = 0; i < childChunks.size(); i++) {
            Document chunk = childChunks.get(i);
            chunk.getMetadata().put("doc_id", docId);
            chunk.getMetadata().put("file_name", originalFilename);
            chunk.getMetadata().put("source", storagePath);
            if (fileType != null) {
                chunk.getMetadata().put("file_type", fileType);
            }
            int parentIndex = mapChildToParentIndex(i, childChunks.size(), parentTexts.size());
            chunk.getMetadata().put("parent_key",
                    parentDocumentStore.buildKey(docId, parentIndex));
        }
        vectorStore.add(childChunks);
        log.info("子文档已存入 pgvector: {} 块", childChunks.size());
    }

    /**
     * 保存文件记录到主表
     */
    private void saveRecord(String docId, String fileName, String fileType, String fileHash,
            String storagePath, String status) {
        DocFileRecord newRecord = DocFileRecord.builder()
                .id(docId)
                .fileName(fileName)
                .fileType(fileType)
                .fileHash(fileHash)
                .storagePath(storagePath)
                .status(status)
                .createTime(LocalDateTime.now())
                .build();
        docFileRecordMapper.insert(newRecord);
    }

    /**
     * 获取文档处理状态
     */
    public String getDocumentStatus(String docId) {
        DocFileRecord record = docFileRecordMapper.selectById(docId);
        return record != null ? record.getStatus() : "UNKNOWN";
    }

    /**
     * 将子文档索引映射到父文档索引（均匀分配）
     */
    private int mapChildToParentIndex(int childIndex, int totalChildren, int totalParents) {
        if (totalParents <= 0)
            return 0;
        return Math.min((int) ((long) childIndex * totalParents / totalChildren), totalParents - 1);
    }

    /**
     * 上传文件到 MinIO
     */
    private String uploadToMinio(byte[] bytes, String fileName, String docId, String contentType) throws Exception {
        boolean found = minioClient.bucketExists(BucketExistsArgs.builder().bucket(bucketName).build());
        if (!found) {
            minioClient.makeBucket(MakeBucketArgs.builder().bucket(bucketName).build());
        }

        String suffix = FileUtil.getSuffix(fileName);
        if (suffix == null)
            suffix = "bin";

        String datePath = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy/MM/dd"));
        String objectName = String.format("%s/%s.%s", datePath, docId, suffix);

        try (InputStream inputStream = new ByteArrayInputStream(bytes)) {
            minioClient.putObject(
                    PutObjectArgs.builder()
                            .bucket(bucketName)
                            .object(objectName)
                            .stream(inputStream, bytes.length, -1)
                            .contentType(contentType)
                            .build());
        }

        log.info("MinIO 上传成功，路径: {}", objectName);
        return objectName;
    }

    /**
     * 混合语义检索（Hybrid Search + 父子索引 + Rerank）
     *
     * <p>
     * 流程：
     * <ol>
     * <li>混合检索（向量 + BM25 via RRF）召回子文档候选集</li>
     * <li>Reranker 精排</li>
     * <li>用父文档替换子文档文本，保证 LLM 拿到完整上下文</li>
     * </ol>
     *
     * @param query     用户的问题
     * @param fileType  (可选) 过滤文件类型
     * @param docId     (可选) 仅在特定文档内搜索
     * @param topK      返回前几条结果
     * @param threshold 相似度阈值（混合检索中仅作参考，实际由 RRF 决定排序）
     */
    public List<Document> search(String query, String fileType, String docId, int topK, double threshold) {
        // 1. 构建过滤条件
        Filter.Expression filterExpression = buildFilterExpression(fileType, docId);

        // 2. 混合检索（向量 + BM25 via RRF），召回 topK*4 个候选子文档
        List<Document> roughResults = hybridSearchService.search(query, topK * 4, filterExpression);

        if (roughResults.isEmpty()) {
            return roughResults;
        }

        // 3. Reranker 精排
        List<Document> rerankedResults = rerankService.rerank(query, roughResults);

        // 4. 截取 topK
        List<Document> topResults = rerankedResults.size() > topK
                ? rerankedResults.subList(0, topK)
                : rerankedResults;

        // 5. 父子索引：用父文档文本替换子文档文本，给 LLM 更完整的上下文
        return expandToParentDocuments(topResults);
    }

    /**
     * 将子文档列表扩展为父文档（从 Redis 读取父文档文本）
     *
     * <p>
     * 如果 Redis 中找不到父文档（如旧数据），则保留子文档原文。
     */
    private List<Document> expandToParentDocuments(List<Document> childDocs) {
        List<Document> expanded = new ArrayList<>();
        // 用 Set 去重，避免同一父文档被多个子文档重复引用
        Set<String> usedParentKeys = new LinkedHashSet<>();

        for (Document child : childDocs) {
            String parentKey = (String) child.getMetadata().get("parent_key");

            if (parentKey != null && !parentKey.isBlank() && !usedParentKeys.contains(parentKey)) {
                String parentText = parentDocumentStore.getParentChunk(parentKey);
                if (parentText != null && !parentText.isBlank()) {
                    // 创建一个新的 Document，使用父文档文本，但保留子文档的 metadata（含分数）
                    Document parentDoc = new Document(parentText, new HashMap<>(child.getMetadata()));
                    parentDoc.getMetadata().put("expanded_from_child", true);
                    expanded.add(parentDoc);
                    usedParentKeys.add(parentKey);
                    continue;
                }
            }

            // 兜底：父文档不存在，使用子文档原文
            expanded.add(child);
        }

        return expanded;
    }

    /**
     * 构建向量检索的过滤表达式
     */
    private Filter.Expression buildFilterExpression(String fileType, String docId) {
        List<String> filters = new ArrayList<>();
        if (fileType != null && !fileType.isEmpty()) {
            filters.add("file_type == '" + fileType + "'");
        }
        if (docId != null && !docId.isEmpty()) {
            filters.add("doc_id == '" + docId + "'");
        }
        if (filters.isEmpty())
            return null;

        String filterStr = String.join(" AND ", filters);
        FilterExpressionTextParser parser = new FilterExpressionTextParser();
        return parser.parse(filterStr);
    }

    /**
     * 获取文件的临时预览/下载链接 (Presigned URL)
     */
    public String getFilePreviewUrl(String docId) {
        DocFileRecord record = docFileRecordMapper.selectById(docId);
        if (record == null) {
            throw new RuntimeException("文档不存在");
        }

        try {
            return minioClient.getPresignedObjectUrl(
                    GetPresignedObjectUrlArgs.builder()
                            .bucket(bucketName)
                            .object(record.getStoragePath())
                            .method(Method.GET)
                            .expiry(1, TimeUnit.HOURS)
                            .build());
        } catch (Exception e) {
            log.error("生成预览链接失败", e);
            throw new RuntimeException("无法获取文件链接");
        }
    }

    /** 与知识库比对：合并查询最大字符数，避免单次 embedding 超长且仅 1 次向量请求 */
    private static final int COMPARE_QUERY_MAX_CHARS = 2000;

    /**
     * 上传文件与知识库比对（按文件聚合分析，使用混合检索）
     * <p>优化：仅做 1 次向量检索（合并前几段为单查询），降低 embedding API 调用次数与 RPM 压力。
     *
     * @param file 用户上传的新文件
     * @param topN 返回最相似的前几个文件
     * @return 文件相似度列表
     */
    public List<FileSimilarityVO> compareUploadedFileWithKB(MultipartFile file, int topN) {
        try {
            // 1. 解析与切片（使用子文档粒度）
            ByteArrayResource resource = new ByteArrayResource(file.getBytes());
            TikaDocumentReader reader = new TikaDocumentReader(resource);
            List<Document> rawDocs = reader.get();
            if (rawDocs.isEmpty())
                return Collections.emptyList();

            List<Document> uploadChunks = CHILD_SPLITTER.apply(rawDocs);

            // 2. 合并前几段为单查询文本（仅 1 次 embedding + 1 次检索）
            StringBuilder mergedQuery = new StringBuilder();
            for (Document chunk : uploadChunks) {
                String text = chunk.getText();
                if (text != null && !text.isBlank()) {
                    if (mergedQuery.length() + text.length() > COMPARE_QUERY_MAX_CHARS) {
                        mergedQuery.append(text, 0, Math.max(0, COMPARE_QUERY_MAX_CHARS - mergedQuery.length()));
                        break;
                    }
                    mergedQuery.append(text).append("\n\n");
                }
            }
            String query = mergedQuery.toString().trim();
            if (query.isEmpty())
                return Collections.emptyList();

            // 3. 单次混合检索，多取一些候选以便按 doc_id 聚合
            int candidateTopK = Math.max(topN * 4, 20);
            List<Document> searchResults = hybridSearchService.search(query, candidateTopK, null);
            if (searchResults == null || searchResults.isEmpty())
                return Collections.emptyList();

            // 4. 按 doc_id 取每文档最高分及对应片段
            Map<String, Double> docBestScore = new HashMap<>();
            Map<String, String> docSnippet = new HashMap<>();
            for (Document res : searchResults) {
                String dbDocId = (String) res.getMetadata().get("doc_id");
                if (dbDocId == null)
                    continue;
                Object distObj = res.getMetadata().get("distance");
                double distance = (distObj instanceof Number) ? ((Number) distObj).doubleValue() : 0.0;
                double score = 1.0 - distance;
                if (score > docBestScore.getOrDefault(dbDocId, 0.0)) {
                    docBestScore.put(dbDocId, score);
                    docSnippet.put(dbDocId, res.getText() != null ? res.getText() : "");
                }
            }

            // 5. 组装返回列表
            List<FileSimilarityVO> resultList = new ArrayList<>();
            for (String id : docBestScore.keySet()) {
                DocFileRecord record = docFileRecordMapper.selectById(id);
                String fileName = (record != null) ? record.getFileName() : "未知文件";
                resultList.add(FileSimilarityVO.builder()
                        .docId(id)
                        .fileName(fileName)
                        .similarity(docBestScore.get(id))
                        .matchSnippet(docSnippet.getOrDefault(id, ""))
                        .build());
            }

            return resultList.stream()
                    .sorted(Comparator.comparingDouble(FileSimilarityVO::getSimilarity).reversed())
                    .limit(topN)
                    .collect(Collectors.toList());

        } catch (Exception e) {
            log.error("文件对比分析失败", e);
            throw new RuntimeException("文件对比分析失败: " + e.getMessage());
        }
    }
}
