package fun.bujj.docaicompareserver.service;

import io.minio.*;
import io.minio.errors.ErrorResponseException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URLConnection;
import java.nio.charset.StandardCharsets;

import cn.hutool.crypto.digest.DigestUtil;

/**
 * MinIO 通用服务：论文文件上传、下载流、后端代理响应。
 * 与知识库共用同一 MinIO Bucket，路径前缀区分（paper/）。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MinioService {

    private final MinioClient minioClient;

    @Value("${minio.bucket-name:doc-files}")
    private String bucketName;

    @Value("${app.base-url:}")
    private String appBaseUrl;

    private static final String PAPER_PREFIX = "paper/";

    /** 按内容去重：同字节只存一份，路径为 paper/by-sha256/{sha256} */
    private static final String PAPER_HASH_PREFIX = PAPER_PREFIX + "by-sha256/";

    private static final String COMPARE_REPORT_PREFIX = "compare-report/";

    private static final String PAPER_REPORT_PREFIX = "paper-report/";

    /**
     * 上传论文文件到 MinIO，返回存储路径（object name）
     */
    public String uploadPaperFile(MultipartFile file) throws Exception {
        byte[] bytes = file.getBytes();
        String fileName = file.getOriginalFilename() != null ? file.getOriginalFilename() : "paper";
        String contentType = file.getContentType();
        return uploadPaperBytes(bytes, fileName, contentType);
    }

    /**
     * 上传字节数组，返回存储路径
     */
    public String uploadPaperBytes(byte[] bytes, String fileName, String contentType) throws Exception {
        ensureBucket();

        String shaHex = DigestUtil.sha256Hex(bytes);
        // 仅用哈希作对象名，避免相同字节因扩展名不同重复占空间
        String objectName = PAPER_HASH_PREFIX + shaHex;

        if (paperObjectExists(objectName)) {
            log.info("MinIO 论文文件已存在（内容 SHA-256 相同），跳过上传: {} ({})", objectName, fileName);
            return objectName;
        }

        try (InputStream inputStream = new ByteArrayInputStream(bytes)) {
            minioClient.putObject(
                    PutObjectArgs.builder()
                            .bucket(bucketName)
                            .object(objectName)
                            .stream(inputStream, bytes.length, -1)
                            .contentType(contentType != null ? contentType : "application/octet-stream")
                            .build());
        }
        log.info("MinIO 论文文件上传成功: {}", objectName);
        return objectName;
    }

    /**
     * 上传对比报告 PDF，路径为 compare-report/{logId}.pdf
     *
     * @return MinIO object key
     */
    public String uploadCompareReportPdf(long logId, byte[] pdf) throws Exception {
        if (pdf == null || pdf.length == 0) {
            throw new IllegalArgumentException("PDF 内容为空");
        }
        ensureBucket();
        String objectName = COMPARE_REPORT_PREFIX + logId + ".pdf";
        try (InputStream inputStream = new ByteArrayInputStream(pdf)) {
            minioClient.putObject(
                    PutObjectArgs.builder()
                            .bucket(bucketName)
                            .object(objectName)
                            .stream(inputStream, pdf.length, -1)
                            .contentType("application/pdf")
                            .build());
        }
        log.info("MinIO 对比报告 PDF 上传成功: {}", objectName);
        return objectName;
    }

    /**
     * 上传文档质检报告 PDF，路径为 paper-report/{taskId}.pdf
     *
     * @return MinIO object key
     */
    public String uploadPaperReportPdf(String taskId, byte[] pdf) throws Exception {
        if (taskId == null || taskId.isBlank()) {
            throw new IllegalArgumentException("任务 ID 不能为空");
        }
        if (pdf == null || pdf.length == 0) {
            throw new IllegalArgumentException("PDF 内容为空");
        }
        ensureBucket();
        String objectName = PAPER_REPORT_PREFIX + taskId.trim() + ".pdf";
        try (InputStream inputStream = new ByteArrayInputStream(pdf)) {
            minioClient.putObject(
                    PutObjectArgs.builder()
                            .bucket(bucketName)
                            .object(objectName)
                            .stream(inputStream, pdf.length, -1)
                            .contentType("application/pdf")
                            .build());
        }
        log.info("MinIO 文档质检报告 PDF 上传成功: {}", objectName);
        return objectName;
    }

    private boolean paperObjectExists(String objectName) throws Exception {
        try {
            minioClient.statObject(
                    StatObjectArgs.builder()
                            .bucket(bucketName)
                            .object(objectName)
                            .build());
            return true;
        } catch (ErrorResponseException e) {
            if (isObjectMissingError(e)) {
                return false;
            }
            throw e;
        }
    }

    /**
     * 根据存储路径获取文件输入流（用于 Tika 解析等）
     */
    public InputStream getObjectStream(String objectName) throws Exception {
        return minioClient.getObject(
                GetObjectArgs.builder()
                        .bucket(bucketName)
                        .object(objectName)
                        .build());
    }

    public StatObjectResponse statObject(String objectName) throws Exception {
        return minioClient.statObject(
                StatObjectArgs.builder()
                        .bucket(bucketName)
                        .object(objectName)
                        .build());
    }

    public boolean deleteObjectIfExists(String objectName) throws Exception {
        if (!StringUtils.hasText(objectName)) {
            return false;
        }
        String normalizedObjectName = objectName.trim();
        try {
            statObject(normalizedObjectName);
        } catch (ErrorResponseException e) {
            if (isObjectMissingError(e)) {
                log.debug("MinIO object already missing, skip delete: {}", normalizedObjectName);
                return false;
            }
            throw e;
        }
        minioClient.removeObject(
                RemoveObjectArgs.builder()
                        .bucket(bucketName)
                        .object(normalizedObjectName)
                        .build());
        log.info("MinIO object deleted: {}", normalizedObjectName);
        return true;
    }

    public ResponseEntity<StreamingResponseBody> streamObject(String objectName, String fileName, boolean inline) throws Exception {
        if (!StringUtils.hasText(objectName)) {
            throw new IllegalArgumentException("MinIO object name is empty");
        }
        String normalizedObjectName = objectName.trim();
        StatObjectResponse stat = statObject(normalizedObjectName);
        String safeFileName = resolveFileName(fileName, normalizedObjectName);
        String contentType = resolveContentType(stat.contentType(), safeFileName);

        StreamingResponseBody body = outputStream -> {
            try (InputStream inputStream = getObjectStream(normalizedObjectName)) {
                inputStream.transferTo(outputStream);
            } catch (Exception e) {
                throw new IOException("Failed to stream MinIO object: " + normalizedObjectName, e);
            }
        };

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(parseMediaType(contentType));
        if (stat.size() >= 0) {
            headers.setContentLength(stat.size());
        }
        headers.setContentDisposition(ContentDisposition.builder(inline ? "inline" : "attachment")
                .filename(safeFileName, StandardCharsets.UTF_8)
                .build());
        headers.setCacheControl("no-store");

        return ResponseEntity.ok()
                .headers(headers)
                .body(body);
    }

    public String buildAppUrl(String path) {
        if (!StringUtils.hasText(path)) {
            return path;
        }
        String normalizedPath = path.startsWith("/") ? path : "/" + path;
        if (!StringUtils.hasText(appBaseUrl)) {
            return normalizedPath;
        }
        String base = appBaseUrl.trim();
        while (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        return base + normalizedPath;
    }

    private static String resolveFileName(String fileName, String objectName) {
        String candidate = StringUtils.hasText(fileName) ? fileName.trim() : null;
        if (!StringUtils.hasText(candidate) && StringUtils.hasText(objectName)) {
            int slash = objectName.lastIndexOf('/');
            candidate = slash >= 0 ? objectName.substring(slash + 1) : objectName;
        }
        if (!StringUtils.hasText(candidate)) {
            candidate = "file";
        }
        return candidate
                .replace('\r', '_')
                .replace('\n', '_')
                .replace('\\', '_')
                .replace('/', '_');
    }

    private static String resolveContentType(String objectContentType, String fileName) {
        if (StringUtils.hasText(objectContentType)) {
            return objectContentType.trim();
        }
        String guessed = URLConnection.guessContentTypeFromName(fileName);
        return StringUtils.hasText(guessed) ? guessed : MediaType.APPLICATION_OCTET_STREAM_VALUE;
    }

    static boolean isObjectMissingError(Exception e) {
        if (!(e instanceof ErrorResponseException errorResponseException)) {
            return false;
        }
        String code = errorResponseException.errorResponse() != null
                ? errorResponseException.errorResponse().code()
                : "";
        return "NoSuchKey".equals(code) || "NotFound".equals(code);
    }

    private static MediaType parseMediaType(String contentType) {
        try {
            return MediaType.parseMediaType(contentType);
        } catch (Exception ignored) {
            return MediaType.APPLICATION_OCTET_STREAM;
        }
    }

    private void ensureBucket() throws Exception {
        if (!minioClient.bucketExists(BucketExistsArgs.builder().bucket(bucketName).build())) {
            minioClient.makeBucket(MakeBucketArgs.builder().bucket(bucketName).build());
        }
    }
}
