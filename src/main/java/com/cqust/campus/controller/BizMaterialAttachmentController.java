package com.cqust.campus.controller;

import com.cqust.campus.common.api.Result;
import com.cqust.campus.common.audit.AuditLog;
import com.cqust.campus.common.util.SecurityUtils;
import com.cqust.campus.service.MaterialAttachmentService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/**
 * 佐证材料附件：学生上传/删除、办件相关人下载（本地对象存储降级）。
 */
@RestController
@RequestMapping("/api/v1/biz/material-attachments")
@Tag(name = "办件链路")
public class BizMaterialAttachmentController {

    private final MaterialAttachmentService attachmentService;

    public BizMaterialAttachmentController(MaterialAttachmentService attachmentService) {
        this.attachmentService = attachmentService;
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @AuditLog(module = "办件链路", action = "上传附件")
    @Operation(summary = "上传附件（PDF/图片/Word ≤10MB，存本地 data/objects 或 MinIO）")
    public Result<Map<String, Object>> upload(@RequestParam Long itemId,
                                              @RequestParam Long materialId,
                                              @RequestPart("file") MultipartFile file) {
        return Result.ok(attachmentService.upload(SecurityUtils.currentUser().getId(),
                itemId, materialId, file));
    }

    @DeleteMapping("/{id}")
    @AuditLog(module = "办件链路", action = "删除附件")
    @Operation(summary = "删除未随办件提交的附件（仅上传人）")
    public Result<Void> delete(@PathVariable Long id) {
        attachmentService.delete(SecurityUtils.currentUser().getId(), id);
        return Result.ok(null);
    }

    @GetMapping("/{id}/download")
    @Operation(summary = "下载附件（申请人、辅导员、审批人、管理员）")
    public ResponseEntity<byte[]> download(@PathVariable Long id) {
        var user = SecurityUtils.currentUser();
        boolean admin = user.getRoles() != null && user.getRoles().contains("ADMIN");
        MaterialAttachmentService.AttachmentFile file = attachmentService.download(user.getId(), admin, id);
        String fileName = file.fileName() == null || file.fileName().isBlank() ? "附件" : file.fileName();
        String encoded = URLEncoder.encode(fileName, StandardCharsets.UTF_8).replace("+", "%20");
        MediaType mediaType = MediaType.APPLICATION_OCTET_STREAM;
        if (file.mimeType() != null && !file.mimeType().isBlank()) {
            try {
                mediaType = MediaType.parseMediaType(file.mimeType());
            } catch (Exception ignored) {
                // 非法 MIME 类型退回二进制流
            }
        }
        return ResponseEntity.ok()
                .contentType(mediaType)
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename*=UTF-8''" + encoded)
                .contentLength(file.content().length)
                .body(file.content());
    }
}
