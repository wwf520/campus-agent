package com.cqust.campus.controller;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.cqust.campus.ai.kb.EsChunkRepository;
import com.cqust.campus.ai.kb.KbIngestCommand;
import com.cqust.campus.ai.kb.KbIngestResult;
import com.cqust.campus.ai.kb.KnowledgeLifecycleResult;
import com.cqust.campus.common.api.Result;
import com.cqust.campus.common.audit.AuditLog;
import com.cqust.campus.common.idempotent.RepeatSubmit;
import com.cqust.campus.domain.entity.KbDocument;
import com.cqust.campus.service.KnowledgeIngestService;
import com.cqust.campus.service.KnowledgeLifecycleService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * 知识库入库接口（管理端）。
 */
@RestController
@RequestMapping("/api/v1/kb")
@Tag(name = "知识库")
public class KbDocumentController {

    private final KnowledgeIngestService knowledgeIngestService;
    private final KnowledgeLifecycleService knowledgeLifecycleService;
    private final EsChunkRepository esChunkRepository;

    public KbDocumentController(KnowledgeIngestService knowledgeIngestService,
                                KnowledgeLifecycleService knowledgeLifecycleService,
                                EsChunkRepository esChunkRepository) {
        this.knowledgeIngestService = knowledgeIngestService;
        this.knowledgeLifecycleService = knowledgeLifecycleService;
        this.esChunkRepository = esChunkRepository;
    }

    @GetMapping("/documents")
    @PreAuthorize("hasAuthority('kb:manage')")
    @Operation(summary = "知识库文档分页列表（按标题/文号筛选，含生效状态）")
    public Result<Page<KbDocument>> listDocuments(
            @RequestParam(defaultValue = "1") long page,
            @RequestParam(defaultValue = "10") long size,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) Integer status) {
        return Result.ok(knowledgeLifecycleService.page(page, size, keyword, status));
    }

    @PostMapping("/documents/{id}/approve")
    @PreAuthorize("hasAuthority('kb:manage')")
    @AuditLog(module = "知识库", action = "文档审核生效")
    @Operation(summary = "审核生效：同文号旧版本自动失效并从检索库隔离")
    public Result<KnowledgeLifecycleResult> approve(@PathVariable Long id) {
        return Result.ok(knowledgeLifecycleService.approve(id));
    }

    @PostMapping("/documents/{id}/offline")
    @PreAuthorize("hasAuthority('kb:manage')")
    @AuditLog(module = "知识库", action = "文档失效")
    @Operation(summary = "文档失效：状态置为未生效并删除 PG 向量与 ES 索引")
    public Result<KnowledgeLifecycleResult> offline(@PathVariable Long id) {
        return Result.ok(knowledgeLifecycleService.offline(id));
    }

    @PostMapping(value = "/documents/ingest", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasAuthority('kb:manage')")
    @RepeatSubmit(intervalSeconds = 5)
    @AuditLog(module = "知识库", action = "文档入库")
    @Operation(summary = "上传政策文件：解析、条款切分、MySQL 入库并生成向量")
    public Result<KbIngestResult> ingest(
            @RequestPart("file") MultipartFile file,
            @RequestParam String title,
            @RequestParam(required = false) String docNo,
            @RequestParam(required = false) String category,
            @RequestParam(required = false) String academicYear,
            @RequestParam(required = false) String educationLevel,
            @RequestParam(required = false) String college,
            @RequestParam(required = false) String applicableObject,
            @RequestParam(required = false) Long sourceOrgId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate effectiveDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate expireDate,
            @RequestParam(required = false, defaultValue = "V1.0") String version) {
        KbIngestCommand command = new KbIngestCommand(
                title, docNo, category, academicYear, educationLevel, college, applicableObject,
                sourceOrgId, effectiveDate, expireDate, version);
        return Result.ok(knowledgeIngestService.ingest(file, command));
    }

    @GetMapping("/chunks/search")
    @PreAuthorize("hasAuthority('kb:manage')")
    @Operation(summary = "条款 BM25 关键词检索（ES + IK，联调验证用）")
    public Result<List<Map<String, Object>>> searchChunks(
            @RequestParam String query,
            @RequestParam(defaultValue = "5") int topK) {
        int size = Math.min(Math.max(topK, 1), 50);
        return Result.ok(esChunkRepository.search(query, size));
    }
}
