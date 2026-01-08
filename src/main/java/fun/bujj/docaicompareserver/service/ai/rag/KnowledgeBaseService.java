package fun.bujj.docaicompareserver.service.ai.rag;

import cn.hutool.core.io.FileUtil;
import cn.hutool.crypto.SecureUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import fun.bujj.docaicompareserver.mapper.DocFileRecordMapper;
import fun.bujj.docaicompareserver.model.entity.DocFileRecord;
import fun.bujj.docaicompareserver.service.ai.tool.RerankService;
import io.minio.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.document.Document;
import org.springframework.ai.reader.tika.TikaDocumentReader;
import org.springframework.ai.transformer.splitter.TokenTextSplitter;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.ai.vectorstore.filter.FilterExpressionTextParser;
import io.minio.http.Method; // 【新增】解决 MinIO Method 报错

import java.util.List;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import fun.bujj.docaicompareserver.model.vo.FileSimilarityVO;

import java.util.*;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class KnowledgeBaseService {

    private final VectorStore vectorStore;
    private final DocFileRecordMapper docFileRecordMapper;

    // 注入 MinIO 客户端
    private final MinioClient minioClient;

    // 注入 RerankService
    private final RerankService rerankService;

    // 从配置文件读取桶名称 (记得在 application.properties 配置 minio.bucket-name)
    @Value("${minio.bucket-name:doc-files}")
    private String bucketName;

    /**
     * 完整流程：上传 -> 存 MinIO -> 存向量 -> 存记录
     */
    @Transactional(rollbackFor = Exception.class)
    public String uploadDocument(MultipartFile file, String fileType) {
        try {
            // 1. 计算文件哈希 (MD5) 防止重复
            String fileHash = SecureUtil.md5(file.getInputStream());

            // 2. 查重：数据库里有了吗？
            DocFileRecord existRecord = docFileRecordMapper.selectOne(
                    new LambdaQueryWrapper<DocFileRecord>().eq(DocFileRecord::getFileHash, fileHash));
            if (existRecord != null) {
                log.info("文件秒传成功 (已存在): {}", file.getOriginalFilename());
                return existRecord.getId();
            }

            // 3. 生成 ID 和 准备资源
            String docId = UUID.randomUUID().toString();
            String originalFilename = file.getOriginalFilename();

            // 读取文件字节 (只读一次，供后续多处使用)
            byte[] fileBytes = file.getBytes();

            // 4. 【核心修改】上传原始文件到 MinIO
            // 返回的是 MinIO 中的对象路径 (例如: 2024/01/05/uuid.docx)
            String storagePath = uploadToMinio(fileBytes, originalFilename, docId, file.getContentType());

            // 5. 解析文档 & 切片 (Vector 逻辑)
            ByteArrayResource resource = new ByteArrayResource(fileBytes);
            TikaDocumentReader reader = new TikaDocumentReader(resource);
            List<Document> rawDocuments = reader.get();
            TokenTextSplitter splitter = new TokenTextSplitter();
            List<Document> chunks = splitter.apply(rawDocuments);

            // 6. 增强 Metadata 并存入向量库
            for (Document chunk : chunks) {
                chunk.getMetadata().put("doc_id", docId);
                chunk.getMetadata().put("file_name", originalFilename);
                chunk.getMetadata().put("source", storagePath);
                if (fileType != null) {
                    chunk.getMetadata().put("file_type", fileType);
                }
            }
            vectorStore.add(chunks); // 存入 pgvector

            // 7. 保存记录到 MySQL/PG 主表
            DocFileRecord newRecord = DocFileRecord.builder()
                    .id(docId)
                    .fileName(originalFilename)
                    .fileType(fileType)
                    .fileHash(fileHash)
                    // 这里存的是 MinIO 的对象路径，未来要下载时用 bucketName + storagePath 获取
                    .storagePath(storagePath)
                    .chunkCount(chunks.size())
                    .createTime(LocalDateTime.now())
                    .build();

            docFileRecordMapper.insert(newRecord);

            log.info("文档处理完成: {}", originalFilename);
            return docId;

        } catch (Exception e) {
            log.error("文件处理失败", e);
            throw new RuntimeException("文件上传失败: " + e.getMessage());
        }
    }

    /**
     * 【新方法】上传文件到 MinIO
     */
    private String uploadToMinio(byte[] bytes, String fileName, String docId, String contentType) throws Exception {
        // 1. 检查桶是否存在，不存在则自动创建
        boolean found = minioClient.bucketExists(BucketExistsArgs.builder().bucket(bucketName).build());
        if (!found) {
            minioClient.makeBucket(MakeBucketArgs.builder().bucket(bucketName).build());
            // 可选：设置桶策略为只读或私有，默认是私有
        }

        // 2. 构造存储路径：按日期归档，避免单文件夹文件过多
        // 格式：yyyy/MM/dd/docId.后缀
        String suffix = FileUtil.getSuffix(fileName); // 使用 Hutool 获取后缀
        if (suffix == null)
            suffix = "bin";

        String datePath = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy/MM/dd"));
        String objectName = String.format("%s/%s.%s", datePath, docId, suffix);

        // 3. 执行上传
        // 使用 ByteArrayInputStream 避免产生本地临时文件
        try (InputStream inputStream = new ByteArrayInputStream(bytes)) {
            minioClient.putObject(
                    PutObjectArgs.builder()
                            .bucket(bucketName)
                            .object(objectName)
                            .stream(inputStream, bytes.length, -1)
                            .contentType(contentType) // 设置 Content-Type 方便浏览器预览
                            .build());
        }

        log.info("MinIO 上传成功，路径: {}", objectName);
        return objectName;
    }

    /**
     * 语义检索
     *
     * @param query     用户的问题
     * @param fileType  (可选) 过滤文件类型，例如 "contract"
     * @param docId     (可选) 仅在特定文档内搜索
     * @param topK      返回前几条结果
     * @param threshold 相似度阈值 (0~1，越大越相似，建议 0.6 以上)
     */
    public List<Document> search(String query, String fileType, String docId, int topK, double threshold) {
        // 1. 构建过滤条件 (保持不变)
        List<String> filters = new ArrayList<>();
        if (fileType != null && !fileType.isEmpty()) {
            filters.add("file_type == '" + fileType + "'");
        }
        if (docId != null && !docId.isEmpty()) {
            filters.add("doc_id == '" + docId + "'");
        }
        String filterExpression = String.join(" AND ", filters);

        SearchRequest.Builder requestBuilder = SearchRequest.builder()
                .query(query)
                // 【关键策略 1】扩大召回范围 (Retrieve)
                // 用户想要前 5 个，我们先从向量库捞 20 个回来给 Reranker 挑
                // 这样即使正确答案在向量搜索里排第 15 名，也能被捞上来
                .topK(topK * 4)
                // 【关键策略 2】降低向量门槛
                // 向量分低没关系，先捞上来再说，让 Reranker 去判断
                .similarityThreshold(0.1);

        if (!filterExpression.isEmpty()) {
            FilterExpressionTextParser parser = new FilterExpressionTextParser();
            requestBuilder.filterExpression(parser.parse(filterExpression));
        }

        // 2. 第一阶段：向量检索 (Retrieve)
        List<Document> roughResults = vectorStore.similaritySearch(requestBuilder.build());

        // 如果向量库都没搜到东西，直接返回
        if (roughResults.isEmpty()) {
            return roughResults;
        }

        // 3. 第二阶段：重排序 (Rerank)
        // 这一步会调用 Qwen 模型进行逐字比对，算出高精度分数
        List<Document> rerankedResults = rerankService.rerank(query, roughResults);

        // 4. 截取最终的 TopK 返回给前端
        if (rerankedResults.size() > topK) {
            return rerankedResults.subList(0, topK);
        }
        return rerankedResults;
    }

    /**
     * 获取文件的临时预览/下载链接 (Presigned URL)
     * 前端拿到这个链接后，可以直接访问 MinIO 下载文件，不需要经过后端流传输
     *
     * @param docId 文档ID
     * @return 带签名的临时 URL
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
                            .method(Method.GET) // 【关键】需要 import io.minio.http.Method;
                            .expiry(1, TimeUnit.HOURS)
                            .build());
        } catch (Exception e) {
            log.error("生成预览链接失败", e);
            throw new RuntimeException("无法获取文件链接");
        }
    }

    /**
     * 上传文件与知识库比对 (按文件聚合分析，并返回所有匹配片段)
     *
     * @param file 用户上传的新文件
     * @param topN 返回最相似的前几个文件
     * @return 文件相似度列表
     */
    public List<FileSimilarityVO> compareUploadedFileWithKB(MultipartFile file, int topN) {
        try {
            // 1. 解析与切片 (保持不变)
            ByteArrayResource resource = new ByteArrayResource(file.getBytes());
            TikaDocumentReader reader = new TikaDocumentReader(resource);
            List<Document> rawDocs = reader.get();
            if (rawDocs.isEmpty())
                return Collections.emptyList();

            TokenTextSplitter splitter = new TokenTextSplitter(800, 350, 5, 10000, true);
            List<Document> uploadChunks = splitter.apply(rawDocs);

            // 【全局统计变量】
            // Key: doc_id
            // Value: 针对每个上传切片，该文档的最高得分列表
            // 例如: DocA -> [0.99, 0.98, 0.99] (代表它在第1、2、3个切片搜索中都表现很好)
            Map<String, List<Double>> docBestScoresMap = new HashMap<>();

            // 用于收集展示片段
            Map<String, Set<String>> snippetMap = new HashMap<>();

            // 取前 5 个切片进行采样分析
            int chunksToProcess = Math.min(uploadChunks.size(), 5);

            for (int i = 0; i < chunksToProcess; i++) {
                Document chunk = uploadChunks.get(i);

                // 限流 (保持不变)
                try {
                    Thread.sleep(300);
                } catch (InterruptedException ignored) {
                }

                List<Document> searchResults = vectorStore.similaritySearch(
                        SearchRequest.builder()
                                .query(Objects.requireNonNull(chunk.getText()))
                                .topK(10) // 搜索前10个
                                .similarityThreshold(0.5)
                                .build());

                if (searchResults == null || searchResults.isEmpty())
                    continue;

                // ================================================================
                // 【核心修改】: 在当前这一轮搜索中，找出每个 doc_id 的最高分
                // ================================================================
                Map<String, Double> currentRoundMaxScore = new HashMap<>();
                Map<String, String> currentRoundSnippet = new HashMap<>();

                for (Document res : searchResults) {
                    String dbDocId = (String) res.getMetadata().get("doc_id");
                    if (dbDocId == null)
                        continue;

                    // 计算当前分
                    Object distObj = res.getMetadata().get("distance");
                    double distance = (distObj instanceof Number) ? ((Number) distObj).doubleValue() : 0.0;
                    double score = 1.0 - distance;

                    // 只有当这个分数比该文档在"本轮"已记录的分数更高时，才更新
                    // 这样保证了对于 切片A，我们只取 doc_id 中最像 切片A 的那一段的分数
                    if (score > currentRoundMaxScore.getOrDefault(dbDocId, 0.0)) {
                        currentRoundMaxScore.put(dbDocId, score);
                        currentRoundSnippet.put(dbDocId, res.getText());
                    }
                }

                // 将本轮的"最高分"记录到全局统计中
                for (Map.Entry<String, Double> entry : currentRoundMaxScore.entrySet()) {
                    String docId = entry.getKey();
                    Double maxScore = entry.getValue();

                    docBestScoresMap.computeIfAbsent(docId, k -> new ArrayList<>()).add(maxScore);

                    // 收集片段
                    snippetMap.computeIfAbsent(docId, k -> new HashSet<>()).add(currentRoundSnippet.get(docId));
                }
            }

            // 4. 计算最终平均分 (总分 / 参与匹配的切片轮数)
            List<FileSimilarityVO> resultList = new ArrayList<>();

            for (String docId : docBestScoresMap.keySet()) {
                List<Double> scores = docBestScoresMap.get(docId);

                // 这里的 count 应该是 chunksToProcess 吗？
                // 不，应该是 scores.size()，表示该文档命中了几个切片。
                // 如果一个文件只命中了 1 个切片，但得分 1.0，它的相似度就是 1.0
                double totalScore = scores.stream().mapToDouble(Double::doubleValue).sum();
                double avgScore = totalScore / scores.size();

                // 查文件名
                DocFileRecord record = docFileRecordMapper.selectById(docId);
                String fileName = (record != null) ? record.getFileName() : "未知文件";

                // 拼接片段
                String joinedSnippets = String.join("\n\n......\n\n", snippetMap.get(docId));

                resultList.add(FileSimilarityVO.builder()
                        .docId(docId)
                        .fileName(fileName)
                        .similarity(avgScore)
                        .matchSnippet(joinedSnippets)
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
