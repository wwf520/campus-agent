package com.cqust.campus.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockMultipartFile;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 对象存储单测：未启用 MinIO 时降级本地目录并可追溯。
 */
class ObjectStorageServiceTest {

    @TempDir
    Path tempDir;

    @Test
    void storeFallsBackToLocalWhenMinioDisabled() {
        ObjectStorageService service = new ObjectStorageService(false, "http://localhost:9000",
                "key", "secret", "campus-files", tempDir.toString());
        MockMultipartFile file = new MockMultipartFile("file", "policy.txt",
                "text/plain", "第一条 测试政策内容".getBytes());

        String url = service.store(file, "kb");

        assertNotNull(url);
        assertTrue(url.startsWith("local://kb/"));
        Path stored = tempDir.resolve(url.substring("local://".length()));
        assertTrue(Files.exists(stored));
    }
}
