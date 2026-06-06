package fun.bujj.docaicompareserver.controller;

import fun.bujj.docaicompareserver.common.Result;
import fun.bujj.docaicompareserver.model.entity.PaperTaskStatus;
import fun.bujj.docaicompareserver.model.vo.AdminCompareReportVO;
import fun.bujj.docaicompareserver.model.vo.AdminDocumentVO;
import fun.bujj.docaicompareserver.model.vo.AdminPageVO;
import fun.bujj.docaicompareserver.model.vo.AdminPaperReportVO;
import fun.bujj.docaicompareserver.service.AdminAccessService;
import fun.bujj.docaicompareserver.service.AdminManagementService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

import java.util.Map;

@RestController
@RequestMapping("/api/admin")
@RequiredArgsConstructor
public class AdminController {

    private final AdminAccessService adminAccessService;
    private final AdminManagementService adminManagementService;

    @GetMapping("/documents")
    public ResponseEntity<Result<AdminPageVO<AdminDocumentVO>>> listDocuments(
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String fileType) {
        if (!adminAccessService.isCurrentUserAdmin()) {
            return forbidden();
        }
        return ok(adminManagementService.listDocuments(page, size, keyword, status, fileType));
    }

    @GetMapping("/documents/{id}/preview")
    public ResponseEntity<StreamingResponseBody> previewDocument(@PathVariable String id) {
        if (!adminAccessService.isCurrentUserAdmin()) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        }
        return adminManagementService.streamDocument(id, true);
    }

    @GetMapping("/documents/{id}/download")
    public ResponseEntity<StreamingResponseBody> downloadDocument(@PathVariable String id) {
        if (!adminAccessService.isCurrentUserAdmin()) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        }
        return adminManagementService.streamDocument(id, false);
    }

    @DeleteMapping("/documents/{id}")
    public ResponseEntity<Result<Map<String, Object>>> deleteDocument(@PathVariable String id) {
        if (!adminAccessService.isCurrentUserAdmin()) {
            return forbidden();
        }
        try {
            adminManagementService.deleteDocument(id);
            return ok(Map.of("deleted", true, "id", id));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Result.error(e.getMessage()));
        } catch (Exception e) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(Result.error(e.getMessage()));
        }
    }

    @GetMapping("/compare-reports")
    public ResponseEntity<Result<AdminPageVO<AdminCompareReportVO>>> listCompareReports(
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String riskLevel) {
        if (!adminAccessService.isCurrentUserAdmin()) {
            return forbidden();
        }
        return ok(adminManagementService.listCompareReports(page, size, keyword, riskLevel));
    }

    @GetMapping("/compare-reports/{id}/report/view")
    public ResponseEntity<StreamingResponseBody> viewCompareReport(@PathVariable Long id) {
        if (!adminAccessService.isCurrentUserAdmin()) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        }
        return adminManagementService.streamCompareReport(id, true);
    }

    @GetMapping("/compare-reports/{id}/report/download")
    public ResponseEntity<StreamingResponseBody> downloadCompareReport(@PathVariable Long id) {
        if (!adminAccessService.isCurrentUserAdmin()) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        }
        return adminManagementService.streamCompareReport(id, false);
    }

    @DeleteMapping("/compare-reports/{id}")
    public ResponseEntity<Result<Map<String, Object>>> deleteCompareReport(@PathVariable Long id) {
        if (!adminAccessService.isCurrentUserAdmin()) {
            return forbidden();
        }
        try {
            adminManagementService.deleteCompareReport(id);
            return ok(Map.of("deleted", true, "id", id));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Result.error(e.getMessage()));
        } catch (Exception e) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(Result.error(e.getMessage()));
        }
    }

    @GetMapping("/paper-reports")
    public ResponseEntity<Result<AdminPageVO<AdminPaperReportVO>>> listPaperReports(
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String status) {
        if (!adminAccessService.isCurrentUserAdmin()) {
            return forbidden();
        }
        return ok(adminManagementService.listPaperReports(page, size, keyword, parsePaperStatus(status)));
    }

    @GetMapping("/paper-reports/{taskId}/file/download")
    public ResponseEntity<StreamingResponseBody> downloadPaperFile(@PathVariable String taskId) {
        if (!adminAccessService.isCurrentUserAdmin()) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        }
        return adminManagementService.streamPaperFile(taskId, false);
    }

    @GetMapping("/paper-reports/{taskId}/report/view")
    public ResponseEntity<StreamingResponseBody> viewPaperReport(@PathVariable String taskId) {
        if (!adminAccessService.isCurrentUserAdmin()) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        }
        return adminManagementService.streamPaperReport(taskId, true);
    }

    @GetMapping("/paper-reports/{taskId}/report/download")
    public ResponseEntity<StreamingResponseBody> downloadPaperReport(@PathVariable String taskId) {
        if (!adminAccessService.isCurrentUserAdmin()) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        }
        return adminManagementService.streamPaperReport(taskId, false);
    }

    @DeleteMapping("/paper-reports/{taskId}")
    public ResponseEntity<Result<Map<String, Object>>> deletePaperReport(@PathVariable String taskId) {
        if (!adminAccessService.isCurrentUserAdmin()) {
            return forbidden();
        }
        try {
            adminManagementService.deletePaperReport(taskId);
            return ok(Map.of("deleted", true, "id", taskId));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Result.error(e.getMessage()));
        } catch (Exception e) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(Result.error(e.getMessage()));
        }
    }

    private static PaperTaskStatus parsePaperStatus(String status) {
        if (!StringUtils.hasText(status)) {
            return null;
        }
        try {
            return PaperTaskStatus.valueOf(status.trim().toUpperCase());
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    private static <T> ResponseEntity<Result<T>> ok(T data) {
        return ResponseEntity.ok(Result.success(data));
    }

    private static <T> ResponseEntity<Result<T>> forbidden() {
        return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Result.forbidden("No administrator permission"));
    }
}
