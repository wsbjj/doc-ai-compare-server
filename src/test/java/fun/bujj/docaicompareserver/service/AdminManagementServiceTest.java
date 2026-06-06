package fun.bujj.docaicompareserver.service;

import fun.bujj.docaicompareserver.mapper.DocCompareLogMapper;
import fun.bujj.docaicompareserver.mapper.DocFileRecordMapper;
import fun.bujj.docaicompareserver.mapper.PaperTaskMapper;
import fun.bujj.docaicompareserver.model.entity.DocCompareLog;
import fun.bujj.docaicompareserver.model.entity.DocFileRecord;
import fun.bujj.docaicompareserver.model.vo.AdminDocumentVO;
import fun.bujj.docaicompareserver.model.vo.AdminPageVO;
import fun.bujj.docaicompareserver.service.ai.rag.ParentDocumentStore;
import io.minio.errors.ErrorResponseException;
import io.minio.messages.ErrorResponse;
import okhttp3.Protocol;
import okhttp3.Request;
import okhttp3.Response;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.ai.vectorstore.VectorStore;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(OutputCaptureExtension.class)
class AdminManagementServiceTest {

    @Test
    void deleteDocumentCleansKnowledgeAssetsButKeepsHistory() throws Exception {
        TestContext context = new TestContext();
        DocFileRecord record = DocFileRecord.builder()
                .id("doc-1")
                .fileName("project.pdf")
                .storagePath("2026/06/06/doc-1.pdf")
                .build();
        when(context.docFileRecordMapper.selectById("doc-1")).thenReturn(record);
        when(context.docFileRecordMapper.deleteById("doc-1")).thenReturn(1);

        context.service.deleteDocument("doc-1");

        verify(context.minioService).deleteObjectIfExists("2026/06/06/doc-1.pdf");
        verify(context.vectorStore).delete(any(org.springframework.ai.vectorstore.filter.Filter.Expression.class));
        verify(context.parentDocumentStore).deleteParentChunksByDocId("doc-1");
        verify(context.docFileRecordMapper).deleteById("doc-1");
        verify(context.docCompareLogMapper, never()).delete(any());
        verify(context.paperTaskMapper, never()).delete(any());
    }

    @Test
    void deleteDocumentStillDeletesDatabaseRowWhenMinioObjectIsAlreadyMissing() throws Exception {
        TestContext context = new TestContext();
        DocFileRecord record = DocFileRecord.builder()
                .id("doc-missing")
                .fileName("missing.doc")
                .storagePath("2026/02/18/missing.doc")
                .build();
        when(context.docFileRecordMapper.selectById("doc-missing")).thenReturn(record);
        when(context.minioService.deleteObjectIfExists("2026/02/18/missing.doc")).thenReturn(false);
        when(context.docFileRecordMapper.deleteById("doc-missing")).thenReturn(1);

        context.service.deleteDocument("doc-missing");

        verify(context.minioService).deleteObjectIfExists("2026/02/18/missing.doc");
        verify(context.vectorStore).delete(any(org.springframework.ai.vectorstore.filter.Filter.Expression.class));
        verify(context.parentDocumentStore).deleteParentChunksByDocId("doc-missing");
        verify(context.docFileRecordMapper).deleteById("doc-missing");
    }

    @Test
    void deleteCompareReportDeletesReportObjectAndDatabaseRow() throws Exception {
        TestContext context = new TestContext();
        DocCompareLog row = DocCompareLog.builder()
                .id(7L)
                .reportPdfObject("compare-report/7.pdf")
                .build();
        when(context.docCompareLogMapper.selectById(7L)).thenReturn(row);
        when(context.docCompareLogMapper.deleteById(7L)).thenReturn(1);

        context.service.deleteCompareReport(7L);

        verify(context.minioService).deleteObjectIfExists("compare-report/7.pdf");
        verify(context.docCompareLogMapper).deleteById(7L);
    }

    @Test
    void listDocumentsTreatsMissingMinioObjectAsMissingWithoutWarn(CapturedOutput output) throws Exception {
        TestContext context = new TestContext();
        DocFileRecord row = DocFileRecord.builder()
                .id("doc-missing")
                .fileName("missing.doc")
                .storagePath("2026/02/18/missing.doc")
                .build();
        when(context.docFileRecordMapper.selectCount(any())).thenReturn(1L);
        when(context.docFileRecordMapper.selectList(any())).thenReturn(List.of(row));
        when(context.minioService.statObject("2026/02/18/missing.doc"))
                .thenThrow(noSuchKey("2026/02/18/missing.doc"));

        AdminPageVO<AdminDocumentVO> page = context.service.listDocuments(1, 20, null, null, null);

        assertEquals(1, page.getTotal());
        assertEquals(1, page.getRecords().size());
        AdminDocumentVO document = page.getRecords().get(0);
        assertFalse(document.isObjectExists());
        assertNull(document.getObjectSize());
        assertFalse(output.getOut().contains("MinIO object stat failed"));
        assertFalse(output.getErr().contains("MinIO object stat failed"));
    }

    private static ErrorResponseException noSuchKey(String objectName) {
        ErrorResponse errorResponse = new ErrorResponse(
                "NoSuchKey",
                "Object does not exist",
                "doc-files",
                objectName,
                "/doc-files/" + objectName,
                "request-id",
                "host-id");
        Request request = new Request.Builder()
                .url("http://localhost:9000/doc-files/" + objectName)
                .head()
                .build();
        Response response = new Response.Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .code(404)
                .message("Not Found")
                .build();
        return new ErrorResponseException(errorResponse, response, "error occurred");
    }

    private static class TestContext {
        private final DocFileRecordMapper docFileRecordMapper = mock(DocFileRecordMapper.class);
        private final DocCompareLogMapper docCompareLogMapper = mock(DocCompareLogMapper.class);
        private final PaperTaskMapper paperTaskMapper = mock(PaperTaskMapper.class);
        private final MinioService minioService = mock(MinioService.class);
        private final VectorStore vectorStore = mock(VectorStore.class);
        private final ParentDocumentStore parentDocumentStore = mock(ParentDocumentStore.class);
        private final AdminManagementService service = new AdminManagementService(
                docFileRecordMapper, docCompareLogMapper, paperTaskMapper,
                minioService, vectorStore, parentDocumentStore);
    }
}
