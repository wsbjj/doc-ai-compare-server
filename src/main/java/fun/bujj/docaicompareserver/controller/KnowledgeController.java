package fun.bujj.docaicompareserver.controller;

import fun.bujj.docaicompareserver.common.Result;
import fun.bujj.docaicompareserver.model.entity.DocFileRecord;
import fun.bujj.docaicompareserver.model.vo.*;
import fun.bujj.docaicompareserver.service.MinioService;
import fun.bujj.docaicompareserver.service.ai.rag.KnowledgeBaseService;
import lombok.RequiredArgsConstructor;
import org.springframework.ai.document.Document;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/knowledge")
@RequiredArgsConstructor
public class KnowledgeController {

    private final KnowledgeBaseService knowledgeBaseService;
    private final MinioService minioService;

    /**
     * 上传文档到知识库（同步，适合小文件）
     */
    @PostMapping("/upload")
    public Result<UploadResultVO> upload(
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "fileType", required = false) String fileType) {
        String docId = knowledgeBaseService.uploadDocument(file, fileType);
        return Result.success(UploadResultVO.builder().docId(docId).build());
    }

    /**
     * 异步上传文档到知识库（推荐用于大文件 / 含图片的 PDF）
     *
     * <p>
     * 立即返回 docId，后台执行 OCR + 向量化。
     * 可通过 {@code GET /status/{docId}} 轮询处理进度。
     */
    @PostMapping("/upload-async")
    public Result<UploadResultVO> uploadAsync(
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "fileType", required = false) String fileType) {
        String docId = knowledgeBaseService.uploadDocumentAsync(file, fileType);
        return Result.success(UploadResultVO.builder().docId(docId).status("PROCESSING").build());
    }

    /**
     * 查询文档处理状态（配合异步上传使用）
     */
    @GetMapping("/status/{docId}")
    public Result<UploadResultVO> getStatus(@PathVariable String docId) {
        String status = knowledgeBaseService.getDocumentStatus(docId);
        return Result.success(UploadResultVO.builder().docId(docId).status(status).build());
    }

    /**
     * 1. 语义搜索接口
     */
    @GetMapping("/search")
    public Result<List<DocumentSearchVO>> search(
            @RequestParam("query") String query,
            @RequestParam(value = "fileType", required = false) String fileType,
            @RequestParam(value = "docId", required = false) String docId,
            @RequestParam(value = "topK", defaultValue = "5") int topK,
            @RequestParam(value = "threshold", defaultValue = "0.6") double threshold) {
        // 1. 获取 Service 结果
        List<Document> results = knowledgeBaseService.search(query, fileType, docId, topK, threshold);

        // 2. 转换并返回
        return Result.success(convertToVOList(results));
    }

    /**
     * 2. 获取文件预览链接
     */
    @GetMapping("/preview/{docId}")
    public Result<FilePreviewVO> getPreviewUrl(@PathVariable String docId) {
        String url = knowledgeBaseService.getFilePreviewUrl(docId);
        return Result.success(FilePreviewVO.builder().docId(docId).url(url).build());
    }

    @GetMapping("/file/{docId}/preview")
    public ResponseEntity<StreamingResponseBody> previewFile(@PathVariable String docId) {
        try {
            DocFileRecord record = knowledgeBaseService.getFileRecord(docId);
            return minioService.streamObject(record.getStoragePath(), record.getFileName(), true);
        } catch (RuntimeException e) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).build();
        } catch (Exception e) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).build();
        }
    }

    /**
     * 3. 上传文件与知识库进行比对 (文件级分析)
     * POST /api/knowledge/compare-upload
     */
    @PostMapping("/compare-upload")
    public Result<List<FileSimilarityVO>> compareWithKnowledgeBase(
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "topK", defaultValue = "5") int topK) {
        // 直接调用修改后的 Service
        List<FileSimilarityVO> results = knowledgeBaseService.compareUploadedFileWithKB(file, topK);
        return Result.success(results);
    }

    // ========================================================================
    // 私有辅助方法 (抽取出的公共逻辑)
    // ========================================================================
    /**
     * 将 Spring AI 的 Document 列表转换为前端友好的 VO 列表
     * 优化逻辑：优先读取 Rerank 分数 > 相似度 > (1 - 距离)
     */
    private List<DocumentSearchVO> convertToVOList(List<Document> documents) {
        return documents.stream().map(doc -> {
            double finalScore = 0.0;

            // 1. 【最高优先级】如果有 rerank_score (重排序分数)，直接使用
            if (doc.getMetadata().containsKey("rerank_score")) {
                Object rerankObj = doc.getMetadata().get("rerank_score");
                if (rerankObj instanceof Number) {
                    finalScore = ((Number) rerankObj).doubleValue();
                }
            }
            // 2. 【次优先级】如果没有 Rerank，尝试计算原始相似度
            else if (doc.getMetadata().containsKey("distance")) {
                Object distanceObj = doc.getMetadata().get("distance");
                if (distanceObj instanceof Number) {
                    double distance = ((Number) distanceObj).doubleValue();
                    // 约定：前端展示的是"相似度"，所以用 1 - distance
                    // 如果 distance 是 0.0007，score 就是 0.9993
                    finalScore = 1.0 - distance;
                }
            }
            // 3. 【保底】如果 metadata 里有 score 字段 (部分 VectorStore 会自动生成)
            else if (doc.getMetadata().containsKey("score")) {
                Object scoreObj = doc.getMetadata().get("score");
                if (scoreObj instanceof Number) {
                    finalScore = ((Number) scoreObj).doubleValue();
                }
            }

            // 构建 VO
            return DocumentSearchVO.builder()
                    .content(doc.getText())
                    .metadata(doc.getMetadata())
                    .score(finalScore) // 现在这里会是 0.99 了
                    .build();
        }).collect(Collectors.toList());
    }
}
