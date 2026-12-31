package com.cqust.campus.controller;

import com.cqust.campus.common.audit.AuditLog;
import com.cqust.campus.common.util.SecurityUtils;
import com.cqust.campus.service.DocumentExportService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.util.Map;

/**
 * P3-06 导出：申请表与材料清单的 Word / PDF 下载。
 */
@RestController
@RequestMapping("/api/v1/biz")
@Tag(name = "办件链路")
public class BizExportController {

    private final DocumentExportService documentExportService;

    public BizExportController(DocumentExportService documentExportService) {
        this.documentExportService = documentExportService;
    }

    @PostMapping("/items/{id}/export")
    @AuditLog(module = "办件链路", action = "导出申请表")
    @Operation(summary = "导出申请表（docx/pdf），使用事项表单配置与当前填写值")
    public ResponseEntity<byte[]> exportForm(@PathVariable Long id,
                                             @RequestParam(defaultValue = "docx") String format,
                                             @RequestBody(required = false) Map<String, String> values) {
        String normalized = documentExportService.normalizeFormat(format);
        long userId = SecurityUtils.currentUser().getId();
        byte[] content = documentExportService.exportForm(userId, id, normalized, values);
        String fileName = documentExportService.itemName(id) + " 申请表." + normalized;
        return download(content, normalized, fileName);
    }

    @GetMapping("/items/{id}/checklist/export")
    @AuditLog(module = "办件链路", action = "导出材料清单")
    @Operation(summary = "导出个性化材料清单（docx/pdf）")
    public ResponseEntity<byte[]> exportChecklist(@PathVariable Long id,
                                                  @RequestParam(defaultValue = "docx") String format) {
        String normalized = documentExportService.normalizeFormat(format);
        long userId = SecurityUtils.currentUser().getId();
        byte[] content = documentExportService.exportChecklist(userId, id, normalized);
        String fileName = documentExportService.itemName(id) + " 材料清单." + normalized;
        return download(content, normalized, fileName);
    }

    private ResponseEntity<byte[]> download(byte[] content, String format, String fileName) {
        ContentDisposition disposition = ContentDisposition.attachment()
                .filename(fileName, StandardCharsets.UTF_8)
                .build();
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(documentExportService.contentType(format)))
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                .contentLength(content.length)
                .body(content);
    }
}
