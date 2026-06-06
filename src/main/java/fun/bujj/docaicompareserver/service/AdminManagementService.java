package fun.bujj.docaicompareserver.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import fun.bujj.docaicompareserver.mapper.DocCompareLogMapper;
import fun.bujj.docaicompareserver.mapper.DocFileRecordMapper;
import fun.bujj.docaicompareserver.mapper.PaperTaskMapper;
import fun.bujj.docaicompareserver.model.entity.DocCompareLog;
import fun.bujj.docaicompareserver.model.entity.DocFileRecord;
import fun.bujj.docaicompareserver.model.entity.PaperTask;
import fun.bujj.docaicompareserver.model.entity.PaperTaskStatus;
import fun.bujj.docaicompareserver.model.vo.AdminCompareReportVO;
import fun.bujj.docaicompareserver.model.vo.AdminDocumentVO;
import fun.bujj.docaicompareserver.model.vo.AdminPageVO;
import fun.bujj.docaicompareserver.model.vo.AdminPaperReportVO;
import fun.bujj.docaicompareserver.service.ai.rag.ParentDocumentStore;
import io.minio.StatObjectResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.FilterExpressionBuilder;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
public class AdminManagementService {

    private final DocFileRecordMapper docFileRecordMapper;
    private final DocCompareLogMapper docCompareLogMapper;
    private final PaperTaskMapper paperTaskMapper;
    private final MinioService minioService;
    private final VectorStore vectorStore;
    private final ParentDocumentStore parentDocumentStore;

    public AdminPageVO<AdminDocumentVO> listDocuments(int page, int size, String keyword, String status, String fileType) {
        int safePage = safePage(page);
        int safeSize = safeSize(size);
        long total = docFileRecordMapper.selectCount(documentQuery(keyword, status, fileType));
        List<AdminDocumentVO> records = docFileRecordMapper.selectList(documentQuery(keyword, status, fileType)
                        .orderByDesc(DocFileRecord::getCreateTime)
                        .last(limitOffset(safePage, safeSize)))
                .stream()
                .map(this::toDocumentVO)
                .toList();
        return page(records, total, safePage, safeSize);
    }

    public AdminPageVO<AdminCompareReportVO> listCompareReports(int page, int size, String keyword, String riskLevel) {
        int safePage = safePage(page);
        int safeSize = safeSize(size);
        long total = docCompareLogMapper.selectCount(compareReportQuery(keyword, riskLevel));
        List<AdminCompareReportVO> records = docCompareLogMapper.selectList(compareReportQuery(keyword, riskLevel)
                        .orderByDesc(DocCompareLog::getCreateTime)
                        .last(limitOffset(safePage, safeSize)))
                .stream()
                .map(this::toCompareReportVO)
                .toList();
        return page(records, total, safePage, safeSize);
    }

    public AdminPageVO<AdminPaperReportVO> listPaperReports(int page, int size, String keyword, PaperTaskStatus status) {
        int safePage = safePage(page);
        int safeSize = safeSize(size);
        long total = paperTaskMapper.selectCount(paperReportQuery(keyword, status));
        List<AdminPaperReportVO> records = paperTaskMapper.selectList(paperReportQuery(keyword, status)
                        .orderByDesc(PaperTask::getCreateTime)
                        .last(limitOffset(safePage, safeSize)))
                .stream()
                .map(this::toPaperReportVO)
                .toList();
        return page(records, total, safePage, safeSize);
    }

    @Transactional(rollbackFor = Exception.class)
    public void deleteDocument(String docId) throws Exception {
        if (!StringUtils.hasText(docId)) {
            throw new IllegalArgumentException("Document id is required");
        }
        String id = docId.trim();
        DocFileRecord record = docFileRecordMapper.selectById(id);
        if (record == null) {
            throw new IllegalArgumentException("Document does not exist: " + id);
        }
        if (StringUtils.hasText(record.getStoragePath())) {
            minioService.deleteObjectIfExists(record.getStoragePath());
        }
        vectorStore.delete(new FilterExpressionBuilder().eq("doc_id", id).build());
        parentDocumentStore.deleteParentChunksByDocId(id);
        int deleted = docFileRecordMapper.deleteById(id);
        if (deleted <= 0) {
            throw new IllegalStateException("Document database row was not deleted: " + id);
        }
    }

    @Transactional(rollbackFor = Exception.class)
    public void deleteCompareReport(Long id) throws Exception {
        if (id == null) {
            throw new IllegalArgumentException("Compare report id is required");
        }
        DocCompareLog row = docCompareLogMapper.selectById(id);
        if (row == null) {
            throw new IllegalArgumentException("Compare report does not exist: " + id);
        }
        if (StringUtils.hasText(row.getReportPdfObject())) {
            minioService.deleteObjectIfExists(row.getReportPdfObject());
        }
        int deleted = docCompareLogMapper.deleteById(id);
        if (deleted <= 0) {
            throw new IllegalStateException("Compare report database row was not deleted: " + id);
        }
    }

    @Transactional(rollbackFor = Exception.class)
    public void deletePaperReport(String taskId) throws Exception {
        if (!StringUtils.hasText(taskId)) {
            throw new IllegalArgumentException("Paper task id is required");
        }
        String id = taskId.trim();
        PaperTask task = paperTaskMapper.selectById(id);
        if (task == null) {
            throw new IllegalArgumentException("Paper report does not exist: " + id);
        }
        if (StringUtils.hasText(task.getMinioUrl())) {
            minioService.deleteObjectIfExists(task.getMinioUrl());
        }
        if (StringUtils.hasText(task.getReportPdfObject())) {
            minioService.deleteObjectIfExists(task.getReportPdfObject());
        }
        int deleted = paperTaskMapper.deleteById(id);
        if (deleted <= 0) {
            throw new IllegalStateException("Paper report database row was not deleted: " + id);
        }
    }

    public ResponseEntity<StreamingResponseBody> streamDocument(String docId, boolean inline) {
        if (!StringUtils.hasText(docId)) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).build();
        }
        DocFileRecord record = docFileRecordMapper.selectById(docId.trim());
        if (record == null || !StringUtils.hasText(record.getStoragePath())) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).build();
        }
        try {
            return minioService.streamObject(record.getStoragePath(), record.getFileName(), inline);
        } catch (Exception e) {
            log.warn("Admin stream document failed: docId={}", docId, e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).build();
        }
    }

    public ResponseEntity<StreamingResponseBody> streamCompareReport(Long id, boolean inline) {
        if (id == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).build();
        }
        DocCompareLog row = docCompareLogMapper.selectById(id);
        if (row == null || !StringUtils.hasText(row.getReportPdfObject())) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).build();
        }
        try {
            return minioService.streamObject(row.getReportPdfObject(), "compare-report-" + id + ".pdf", inline);
        } catch (Exception e) {
            log.warn("Admin stream compare report failed: id={}", id, e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).build();
        }
    }

    public ResponseEntity<StreamingResponseBody> streamPaperFile(String taskId, boolean inline) {
        if (!StringUtils.hasText(taskId)) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).build();
        }
        PaperTask task = paperTaskMapper.selectById(taskId.trim());
        if (task == null || !StringUtils.hasText(task.getMinioUrl())) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).build();
        }
        try {
            return minioService.streamObject(task.getMinioUrl(), task.getFileName(), inline);
        } catch (Exception e) {
            log.warn("Admin stream paper file failed: taskId={}", taskId, e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).build();
        }
    }

    public ResponseEntity<StreamingResponseBody> streamPaperReport(String taskId, boolean inline) {
        if (!StringUtils.hasText(taskId)) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).build();
        }
        PaperTask task = paperTaskMapper.selectById(taskId.trim());
        if (task == null || !StringUtils.hasText(task.getReportPdfObject())) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).build();
        }
        try {
            return minioService.streamObject(task.getReportPdfObject(), "paper-report-" + task.getId() + ".pdf", inline);
        } catch (Exception e) {
            log.warn("Admin stream paper report failed: taskId={}", taskId, e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).build();
        }
    }

    private LambdaQueryWrapper<DocFileRecord> documentQuery(String keyword, String status, String fileType) {
        LambdaQueryWrapper<DocFileRecord> query = new LambdaQueryWrapper<>();
        if (StringUtils.hasText(keyword)) {
            String kw = keyword.trim();
            query.and(w -> w.like(DocFileRecord::getFileName, kw)
                    .or().like(DocFileRecord::getId, kw)
                    .or().like(DocFileRecord::getStoragePath, kw));
        }
        if (StringUtils.hasText(status)) {
            query.eq(DocFileRecord::getStatus, status.trim());
        }
        if (StringUtils.hasText(fileType)) {
            query.eq(DocFileRecord::getFileType, fileType.trim());
        }
        return query;
    }

    private LambdaQueryWrapper<DocCompareLog> compareReportQuery(String keyword, String riskLevel) {
        LambdaQueryWrapper<DocCompareLog> query = new LambdaQueryWrapper<>();
        if (StringUtils.hasText(keyword)) {
            String kw = keyword.trim();
            query.and(w -> {
                if (kw.matches("\\d+")) {
                    w.eq(DocCompareLog::getId, Long.parseLong(kw)).or();
                }
                w.like(DocCompareLog::getBaseFileName, kw)
                        .or().like(DocCompareLog::getCompareFileName, kw)
                        .or().like(DocCompareLog::getCreateBy, kw)
                        .or().like(DocCompareLog::getReportPdfObject, kw);
            });
        }
        if (StringUtils.hasText(riskLevel)) {
            query.eq(DocCompareLog::getRiskLevel, riskLevel.trim());
        }
        return query;
    }

    private LambdaQueryWrapper<PaperTask> paperReportQuery(String keyword, PaperTaskStatus status) {
        LambdaQueryWrapper<PaperTask> query = new LambdaQueryWrapper<>();
        if (StringUtils.hasText(keyword)) {
            String kw = keyword.trim();
            query.and(w -> w.like(PaperTask::getId, kw)
                    .or().like(PaperTask::getFileName, kw)
                    .or().like(PaperTask::getCreateBy, kw)
                    .or().like(PaperTask::getReportPdfObject, kw)
                    .or().like(PaperTask::getMinioUrl, kw));
        }
        if (status != null) {
            query.eq(PaperTask::getStatus, status);
        }
        return query;
    }

    private AdminDocumentVO toDocumentVO(DocFileRecord row) {
        ObjectInfo objectInfo = objectInfo(row.getStoragePath());
        return AdminDocumentVO.builder()
                .id(row.getId())
                .fileName(row.getFileName())
                .fileType(row.getFileType())
                .fileHash(row.getFileHash())
                .storagePath(row.getStoragePath())
                .chunkCount(row.getChunkCount())
                .status(row.getStatus())
                .createTime(row.getCreateTime())
                .objectExists(objectInfo.exists())
                .objectSize(objectInfo.size())
                .previewUrl(minioService.buildAppUrl("/api/admin/documents/" + row.getId() + "/preview"))
                .downloadUrl(minioService.buildAppUrl("/api/admin/documents/" + row.getId() + "/download"))
                .build();
    }

    private AdminCompareReportVO toCompareReportVO(DocCompareLog row) {
        ObjectInfo reportInfo = objectInfo(row.getReportPdfObject());
        return AdminCompareReportVO.builder()
                .id(row.getId())
                .baseDocId(row.getBaseDocId())
                .compareDocId(row.getCompareDocId())
                .baseFileName(row.getBaseFileName())
                .compareFileName(row.getCompareFileName())
                .similarity(row.getSimilarity())
                .riskLevel(row.getRiskLevel())
                .resultSummary(row.getResultSummary())
                .processTimeMs(row.getProcessTimeMs())
                .tokenUsage(row.getTokenUsage())
                .savedManHours(row.getSavedManHours())
                .createBy(row.getCreateBy())
                .reportPdfObject(row.getReportPdfObject())
                .createTime(row.getCreateTime())
                .hasReport(StringUtils.hasText(row.getReportPdfObject()))
                .reportObjectExists(reportInfo.exists())
                .reportObjectSize(reportInfo.size())
                .reportViewUrl(StringUtils.hasText(row.getReportPdfObject())
                        ? minioService.buildAppUrl("/api/admin/compare-reports/" + row.getId() + "/report/view")
                        : null)
                .reportDownloadUrl(StringUtils.hasText(row.getReportPdfObject())
                        ? minioService.buildAppUrl("/api/admin/compare-reports/" + row.getId() + "/report/download")
                        : null)
                .build();
    }

    private AdminPaperReportVO toPaperReportVO(PaperTask row) {
        ObjectInfo fileInfo = objectInfo(row.getMinioUrl());
        ObjectInfo reportInfo = objectInfo(row.getReportPdfObject());
        return AdminPaperReportVO.builder()
                .taskId(row.getId())
                .fileName(row.getFileName())
                .minioUrl(row.getMinioUrl())
                .status(row.getStatus())
                .reportPdfObject(row.getReportPdfObject())
                .createBy(row.getCreateBy())
                .stage(row.getStage())
                .progress(row.getProgress())
                .createTime(row.getCreateTime())
                .fileObjectExists(fileInfo.exists())
                .fileObjectSize(fileInfo.size())
                .reportObjectExists(reportInfo.exists())
                .reportObjectSize(reportInfo.size())
                .fileDownloadUrl(StringUtils.hasText(row.getMinioUrl())
                        ? minioService.buildAppUrl("/api/admin/paper-reports/" + row.getId() + "/file/download")
                        : null)
                .reportViewUrl(StringUtils.hasText(row.getReportPdfObject())
                        ? minioService.buildAppUrl("/api/admin/paper-reports/" + row.getId() + "/report/view")
                        : null)
                .reportDownloadUrl(StringUtils.hasText(row.getReportPdfObject())
                        ? minioService.buildAppUrl("/api/admin/paper-reports/" + row.getId() + "/report/download")
                        : null)
                .build();
    }

    private ObjectInfo objectInfo(String objectName) {
        if (!StringUtils.hasText(objectName)) {
            return new ObjectInfo(false, null);
        }
        try {
            StatObjectResponse stat = minioService.statObject(objectName.trim());
            return new ObjectInfo(true, stat.size());
        } catch (Exception e) {
            if (MinioService.isObjectMissingError(e)) {
                log.debug("MinIO object missing: {}", objectName);
                return new ObjectInfo(false, null);
            }
            log.warn("MinIO object stat failed: {}", objectName, e);
            return new ObjectInfo(false, null);
        }
    }

    private static int safePage(int page) {
        return Math.max(page, 1);
    }

    private static int safeSize(int size) {
        return Math.max(1, Math.min(size, 100));
    }

    private static String limitOffset(int page, int size) {
        int offset = (page - 1) * size;
        return "LIMIT " + size + " OFFSET " + offset;
    }

    private static <T> AdminPageVO<T> page(List<T> records, long total, int page, int size) {
        return AdminPageVO.<T>builder()
                .records(records)
                .total(total)
                .page(page)
                .size(size)
                .build();
    }

    private record ObjectInfo(boolean exists, Long size) {
    }
}
