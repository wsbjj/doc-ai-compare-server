package fun.bujj.docaicompareserver.service;

import io.minio.*;
import io.minio.http.Method;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.concurrent.TimeUnit;

import cn.hutool.core.io.FileUtil;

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

        String suffix = FileUtil.getSuffix(fileName);
        if (suffix == null) suffix = "bin";
        String datePath = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy/MM/dd"));
        String objectName = PAPER_PREFIX + datePath + "/" + java.util.UUID.randomUUID() + "." + suffix;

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
        return minioClient.getPresignedObjectUrl(
                GetPresignedObjectUrlArgs.builder()
                        .bucket(bucketName)
                        .object(objectName)
                        .method(Method.GET)
                        .expiry(expiryHours, TimeUnit.HOURS)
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
