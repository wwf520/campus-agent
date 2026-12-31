package com.cqust.campus.controller;

import com.cqust.campus.ai.kb.KbPreviewResult;
import com.cqust.campus.common.api.Result;
import com.cqust.campus.common.audit.AuditLog;
import com.cqust.campus.service.KbPreviewService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * 知识库接口：上传解析预览（管理端）。
 */
@RestController
@RequestMapping("/api/v1/kb")
@Tag(name = "知识库")
public class KbPreviewController {

    private final KbPreviewService kbPreviewService;

    public KbPreviewController(KbPreviewService kbPreviewService) {
        this.kbPreviewService = kbPreviewService;
    }

    @PostMapping("/preview")
    @PreAuthorize("hasAuthority('kb:manage')")
    @AuditLog(module = "知识库", action = "解析预览")
    @Operation(summary = "上传政策文件并预览条款切分结果")
    public Result<KbPreviewResult> preview(@RequestPart("file") MultipartFile file) {
        return Result.ok(kbPreviewService.preview(file));
    }
}
