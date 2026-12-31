package com.cqust.campus.service;

import io.minio.BucketExistsArgs;
import io.minio.MakeBucketArgs;
import io.minio.MinioClient;
import io.minio.PutObjectArgs;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.UUID;

/**
 * 对象存储（报告 §2.3.2/§2.3.7）：政策原文与材料模板存 MinIO，库内只保存访问路径；
 * 未配置 MinIO 时降级本地目录（local:// 前缀），保证演示环境可用。
 */
@Service
public class ObjectStorageService {

    private static final Logger log = LoggerFactory.getLogger(ObjectStorageService.class);
    private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("yyyyMM");

    private final boolean enabled;
    private final String bucket;
    private final Path localBaseDir;
    private final MinioClient minioClient;

    public ObjectStorageService(@Value("${campus.minio.enabled:false}") boolean enabled,
                                @Value("${campus.minio.endpoint:http://localhost:9000}") String endpoint,
                                @Value("${campus.minio.access-key:campusadmin}") String accessKey,
                                @Value("${campus.minio.secret-key:CampusAdmin@2026}") String secretKey,
                                @Value("${campus.minio.bucket:campus-files}") String bucket,
                                @Value("${campus.minio.local-dir:data/objects}") String localDir) {
        this.enabled = enabled;
        this.bucket = bucket;
        this.localBaseDir = Path.of(localDir);
        MinioClient client = null;
        if (enabled) {
            try {
                client = MinioClient.builder()
                        .endpoint(endpoint)
                        .credentials(accessKey, secretKey)
                        .build();
            } catch (Exception e) {
                log.warn("MinIO 客户端初始化失败，降级本地存储: {}", e.getMessage());
            }
        }
        this.minioClient = client;
    }

    /**
     * 存储上传文件，返回可追溯的访问路径：minio://bucket/key 或 local://key。
     */
    public String store(MultipartFile file, String category) {
        String original = file.getOriginalFilename() == null ? "file" : file.getOriginalFilename();
        String ext = original.contains(".") ? original.substring(original.lastIndexOf('.')) : "";
        String objectKey = category + "/" + LocalDate.now().format(MONTH) + "/"
                + UUID.randomUUID().toString().replace("-", "") + ext;
        if (minioClient != null) {
            try (InputStream inputStream = file.getInputStream()) {
                boolean exists = minioClient.bucketExists(BucketExistsArgs.builder().bucket(bucket).build());
                if (!exists) {
                    minioClient.makeBucket(MakeBucketArgs.builder().bucket(bucket).build());
                }
                minioClient.putObject(PutObjectArgs.builder()
                        .bucket(bucket)
                        .object(objectKey)
                        .stream(inputStream, file.getSize(), -1)
                        .contentType(file.getContentType())
                        .build());
                return "minio://" + bucket + "/" + objectKey;
            } catch (Exception e) {
                log.warn("MinIO 上传失败，降级本地存储: {}", e.getMessage());
            }
        }
        try {
            Path target = localBaseDir.resolve(objectKey);
            Files.createDirectories(target.getParent());
            file.transferTo(target.toAbsolutePath().toFile());
            return "local://" + objectKey;
        } catch (Exception e) {
            log.error("本地对象存储写入失败: {}", e.getMessage());
            return null;
        }
    }

    /**
     * 读取对象内容（local:// 读本地文件；minio:// 走 getObject）。
     */
    public java.io.InputStream load(String storagePath) throws Exception {
        if (storagePath == null || storagePath.isBlank()) {
            throw new IllegalStateException("存储路径为空");
        }
        if (storagePath.startsWith("minio://") && minioClient != null) {
            String objectKey = storagePath.substring("minio://".length() + bucket.length() + 1);
            return minioClient.getObject(io.minio.GetObjectArgs.builder()
                    .bucket(bucket)
                    .object(objectKey)
                    .build());
        }
        if (storagePath.startsWith("local://")) {
            Path target = localBaseDir.resolve(storagePath.substring("local://".length()));
            return Files.newInputStream(target);
        }
        throw new IllegalStateException("无法识别的存储路径：" + storagePath);
    }

    public boolean isMinioEnabled() {
        return minioClient != null;
    }

    /** 删除对象文件（本地文件或 MinIO 对象），失败只记录日志不影响业务。 */
    public void delete(String storagePath) {
        if (storagePath == null || storagePath.isBlank()) {
            return;
        }
        try {
            if (storagePath.startsWith("minio://") && minioClient != null) {
                String objectKey = storagePath.substring("minio://".length() + bucket.length() + 1);
                minioClient.removeObject(io.minio.RemoveObjectArgs.builder()
                        .bucket(bucket)
                        .object(objectKey)
                        .build());
            } else if (storagePath.startsWith("local://")) {
                Path target = localBaseDir.resolve(storagePath.substring("local://".length()));
                Files.deleteIfExists(target);
            }
        } catch (Exception e) {
            log.warn("对象删除失败 {}: {}", storagePath, e.getMessage());
        }
    }
}
