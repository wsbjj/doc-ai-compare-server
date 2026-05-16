package fun.bujj.docaicompareserver.service;

import io.minio.*;
import io.minio.errors.ErrorResponseException;
import io.minio.http.Method;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import cn.hutool.crypto.digest.DigestUtil;

/**
 * MinIO 通用服务：论文文件上传、下载流、预签名 URL。
 * 与知识库共用同一 MinIO Bucket，路径前缀区分（paper/）。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MinioService {

    private final MinioClient minioClient;

    @Value("${minio.bucket-name:doc-files}")
    private String bucketName;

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
            String code = e.errorResponse() != null ? e.errorResponse().code() : "";
            if ("NoSuchKey".equals(code) || "NotFound".equals(code)) {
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

    /**
     * 获取预签名下载 URL，默认 1 小时有效
     */
    public String getPresignedUrl(String objectName, int expiryHours) throws Exception {
        return getPresignedUrl(objectName, expiryHours, null);
    }

    public String getPresignedUrl(String objectName, int expiryHours, String contentDisposition) throws Exception {
        Map<String, String> extraQueryParams = new HashMap<>(1);
        if (contentDisposition != null && !contentDisposition.isBlank()) {
            extraQueryParams.put("response-content-disposition", contentDisposition);
        }
        return minioClient.getPresignedObjectUrl(
                GetPresignedObjectUrlArgs.builder()
                        .bucket(bucketName)
                        .object(objectName)
                        .method(Method.GET)
                        .expiry(expiryHours, TimeUnit.HOURS)
                        .extraQueryParams(extraQueryParams)
                        .build());
    }

    public String getPresignedUrl(String objectName) throws Exception {
        return getPresignedUrl(objectName, 1);
    }

    private void ensureBucket() throws Exception {
        if (!minioClient.bucketExists(BucketExistsArgs.builder().bucket(bucketName).build())) {
            minioClient.makeBucket(MakeBucketArgs.builder().bucket(bucketName).build());
        }
    }
}
