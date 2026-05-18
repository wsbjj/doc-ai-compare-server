package fun.bujj.docaicompareserver.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import fun.bujj.docaicompareserver.common.Result;
import fun.bujj.docaicompareserver.model.dto.PaperQualityReport;
import fun.bujj.docaicompareserver.model.entity.PaperTask;
import fun.bujj.docaicompareserver.model.vo.PaperTaskVO;
import fun.bujj.docaicompareserver.service.MinioService;
import fun.bujj.docaicompareserver.service.PaperTaskService;
import lombok.Builder;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URLConnection;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Locale;
import java.util.Map;

/**
 * HiAgent 专用论文质检控制器：
 * - 支持 JSON 传 file/fileUrl（文件下载地址）
 * - 后端下载文件后，复用 PaperTaskService 提交质检任务
 */
@Slf4j
@RestController
@RequestMapping("/api/hiagent/paper")
@RequiredArgsConstructor
public class HiAgentPaperController {

    private final PaperTaskService paperTaskService;
    private final MinioService minioService;
    private final ObjectMapper objectMapper;

    private final OkHttpClient httpClient = new OkHttpClient.Builder()
            .connectTimeout(Duration.ofSeconds(10))
            .readTimeout(Duration.ofSeconds(60))
            .writeTimeout(Duration.ofSeconds(30))
            .followRedirects(true)
            .build();

    @PostMapping("/submit-by-url")
    public Result<PaperTaskVO> submitByUrl(@RequestBody SubmitByUrlRequest request) {
        String fileUrl = request == null ? null : request.resolveFileUrl();
        boolean async = request == null || request.getAsync() == null || request.getAsync();
        if (fileUrl == null || fileUrl.isBlank()) {
            return Result.error("请提供 file 或 fileUrl（可下载文件地址）");
        }

        try {
            UrlFileData fileData = downloadFile(fileUrl.trim());
            MultipartFile multipartFile = new InMemoryMultipartFile(
                    fileData.fileName(),
                    fileData.contentType(),
                    fileData.bytes());

            PaperTask task = paperTaskService.createTask(multipartFile);
            if (async) {
                paperTaskService.runCheckAsync(task.getId());
                return Result.success(toVO(task, null, null));
            }

            paperTaskService.runCheckSync(task.getId());
            task = paperTaskService.getTask(task.getId());
            String downloadUrl = buildHiAgentFileDownloadUrl(task);
            return Result.success(toVO(task, downloadUrl, parseReport(task.getResultJson())));
        } catch (Exception e) {
            log.error("HiAgent 提交论文质检失败, fileUrl={}", fileUrl, e);
            return Result.error("提交失败: " + e.getMessage());
        }
    }

    @GetMapping("/status/{taskId}")
    public Result<PaperTaskVO> getStatus(@PathVariable String taskId) {
        PaperTask task = paperTaskService.getTask(taskId);
        if (task == null) {
            return Result.error("任务不存在");
        }
        return Result.success(toVO(task, null, null));
    }

    @GetMapping("/result/{taskId}")
    public Result<PaperTaskVO> getResult(@PathVariable String taskId) {
        PaperTask task = paperTaskService.getTask(taskId);
        if (task == null) {
            return Result.error("任务不存在");
        }
        String downloadUrl = buildHiAgentFileDownloadUrl(task);
        return Result.success(toVO(task, downloadUrl, parseReport(task.getResultJson())));
    }

    @GetMapping("/file/{taskId}/download")
    public ResponseEntity<StreamingResponseBody> downloadPaperFile(@PathVariable String taskId) {
        PaperTask task = paperTaskService.getTask(taskId);
        if (task == null || task.getMinioUrl() == null || task.getMinioUrl().isBlank()) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).build();
        }
        try {
            return minioService.streamObject(task.getMinioUrl(), task.getFileName(), false);
        } catch (Exception e) {
            log.warn("Stream HiAgent paper file failed: taskId={}", taskId, e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).build();
        }
    }

    private UrlFileData downloadFile(String fileUrl) throws IOException {
        Request req = new Request.Builder().url(fileUrl).get().build();
        try (Response resp = httpClient.newCall(req).execute()) {
            if (!resp.isSuccessful()) {
                throw new IOException("下载文件失败: HTTP " + resp.code());
            }
            ResponseBody body = resp.body();
            if (body == null) {
                throw new IOException("下载文件失败: 响应体为空");
            }
            byte[] bytes = body.bytes();
            if (bytes.length == 0) {
                throw new IOException("下载文件失败: 文件为空");
            }

            String contentType = resp.header("Content-Type");
            String contentDisposition = resp.header("Content-Disposition");
            String fileName = extractFileName(contentDisposition, fileUrl, contentType);
            return new UrlFileData(fileName, contentType, bytes);
        }
    }

    private static String extractFileName(String contentDisposition, String fileUrl, String contentType) {
        String byHeader = parseFileNameFromDisposition(contentDisposition);
        if (byHeader != null && !byHeader.isBlank()) {
            return byHeader;
        }

        String byUrl = parseFileNameFromUrl(fileUrl);
        if (byUrl != null && !byUrl.isBlank()) {
            return byUrl;
        }

        String ext = guessExtensionByContentType(contentType);
        return "paper" + ext;
    }

    private static String parseFileNameFromDisposition(String contentDisposition) {
        if (contentDisposition == null || contentDisposition.isBlank()) {
            return null;
        }
        String lower = contentDisposition.toLowerCase(Locale.ROOT);
        int idx = lower.indexOf("filename=");
        if (idx < 0) {
            return null;
        }
        String part = contentDisposition.substring(idx + 9).trim();
        if (part.startsWith("\"")) {
            int end = part.indexOf('"', 1);
            if (end > 1) {
                return part.substring(1, end);
            }
        }
        int semicolon = part.indexOf(';');
        return (semicolon > 0 ? part.substring(0, semicolon) : part).trim();
    }

    private static String parseFileNameFromUrl(String fileUrl) {
        if (fileUrl == null || fileUrl.isBlank()) {
            return null;
        }
        int q = fileUrl.indexOf('?');
        String clean = q >= 0 ? fileUrl.substring(0, q) : fileUrl;
        int slash = clean.lastIndexOf('/');
        if (slash < 0 || slash == clean.length() - 1) {
            return null;
        }
        return clean.substring(slash + 1);
    }

    private static String guessExtensionByContentType(String contentType) {
        if (contentType == null || contentType.isBlank()) {
            return ".docx";
        }
        String ct = contentType.toLowerCase(Locale.ROOT);
        if (ct.contains("pdf")) return ".pdf";
        if (ct.contains("word")) return ".docx";
        if (ct.contains("text/plain")) return ".txt";
        return ".docx";
    }

    private String buildHiAgentFileDownloadUrl(PaperTask task) {
        if (task == null || task.getId() == null || task.getMinioUrl() == null || task.getMinioUrl().isBlank()) {
            return null;
        }
        return minioService.buildAppUrl("/api/hiagent/paper/file/" + task.getId() + "/download");
    }

    private PaperTaskVO toVO(PaperTask task, String downloadUrl, PaperQualityReport report) {
        return PaperTaskVO.builder()
                .taskId(task.getId())
                .fileName(task.getFileName())
                .status(task.getStatus())
                .createBy(task.getCreateBy())
                .reportPdfObject(task.getReportPdfObject())
                .stage(task.getStage())
                .progress(task.getProgress())
                .agentStatus(parseAgentStatus(task.getAgentStatusJson()))
                .downloadUrl(downloadUrl)
                .resultJson(task.getResultJson())
                .report(report)
                .createTime(task.getCreateTime())
                .build();
    }

    private PaperQualityReport parseReport(String resultJson) {
        if (resultJson == null || resultJson.isBlank()) return null;
        try {
            return objectMapper.readValue(resultJson, PaperQualityReport.class);
        } catch (Exception e) {
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    private Map<String, String> parseAgentStatus(String agentStatusJson) {
        if (agentStatusJson == null || agentStatusJson.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readValue(agentStatusJson, Map.class);
        } catch (Exception e) {
            return null;
        }
    }

    @Data
    public static class SubmitByUrlRequest {
        /**
         * 兼容 HiAgent 默认入参命名：file
         */
        private String file;
        /**
         * 语义化命名：fileUrl
         */
        private String fileUrl;
        /**
         * true=异步，false=同步
         */
        private Boolean async;

        public String resolveFileUrl() {
            if (fileUrl != null && !fileUrl.isBlank()) return fileUrl;
            return file;
        }
    }

    @Builder
    private record UrlFileData(String fileName, String contentType, byte[] bytes) {
    }

    /**
     * 用内存字节构建 MultipartFile，复用既有 createTask 流程。
     */
    private static class InMemoryMultipartFile implements MultipartFile {
        private final String fileName;
        private final String contentType;
        private final byte[] bytes;

        private InMemoryMultipartFile(String fileName, String contentType, byte[] bytes) {
            this.fileName = sanitizeFileName(fileName);
            this.contentType = contentType == null || contentType.isBlank()
                    ? URLConnection.guessContentTypeFromName(this.fileName)
                    : contentType;
            this.bytes = bytes;
        }

        @Override
        public String getName() {
            return "file";
        }

        @Override
        public String getOriginalFilename() {
            return fileName;
        }

        @Override
        public String getContentType() {
            return contentType;
        }

        @Override
        public boolean isEmpty() {
            return bytes == null || bytes.length == 0;
        }

        @Override
        public long getSize() {
            return bytes.length;
        }

        @Override
        public byte[] getBytes() {
            return bytes;
        }

        @Override
        public InputStream getInputStream() {
            return new ByteArrayInputStream(bytes);
        }

        @Override
        public void transferTo(java.io.File dest) throws IOException {
            java.nio.file.Files.write(dest.toPath(), bytes);
        }

        private static String sanitizeFileName(String fileName) {
            if (fileName == null || fileName.isBlank()) {
                return "paper.docx";
            }
            String safe = fileName.replace("\\", "_").replace("/", "_");
            if (safe.length() > 200) {
                return safe.substring(safe.length() - 200);
            }
            return new String(safe.getBytes(StandardCharsets.UTF_8), StandardCharsets.UTF_8);
        }
    }
}
