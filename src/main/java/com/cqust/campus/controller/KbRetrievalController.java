package com.cqust.campus.controller;

import com.cqust.campus.ai.retrieval.HybridRetrievalResult;
import com.cqust.campus.ai.retrieval.RetrievalFilter;
import com.cqust.campus.common.api.ErrorCode;
import com.cqust.campus.common.api.Result;
import com.cqust.campus.common.exception.BusinessException;
import com.cqust.campus.domain.entity.KbChunk;
import com.cqust.campus.domain.entity.KbDocument;
import com.cqust.campus.mapper.KbChunkMapper;
import com.cqust.campus.mapper.KbDocumentMapper;
import com.cqust.campus.service.HybridRetrievalService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 混合检索接口（P1-07）：向量 + BM25 → RRF → 重排。
 */
@RestController
@RequestMapping("/api/v1/kb")
@Tag(name = "知识库")
public class KbRetrievalController {

    private final HybridRetrievalService hybridRetrievalService;
    private final KbChunkMapper chunkMapper;
    private final KbDocumentMapper documentMapper;

    public KbRetrievalController(HybridRetrievalService hybridRetrievalService,
                                 KbChunkMapper chunkMapper,
                                 KbDocumentMapper documentMapper) {
        this.hybridRetrievalService = hybridRetrievalService;
        this.chunkMapper = chunkMapper;
        this.documentMapper = documentMapper;
    }

    @GetMapping("/chunks/{id}")
    @Operation(summary = "条款原文（对话引用溯源）")
    public Result<Map<String, Object>> chunkDetail(@PathVariable Long id) {
        KbChunk chunk = chunkMapper.selectById(id);
        if (chunk == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "条款不存在：" + id);
        }
        KbDocument document = documentMapper.selectById(chunk.getDocumentId());
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("chunkId", chunk.getId());
        data.put("documentId", chunk.getDocumentId());
        data.put("docTitle", document == null ? null : document.getTitle());
        data.put("docNo", document == null ? null : document.getDocNo());
        data.put("docStatus", document == null ? null : document.getStatus());
        data.put("chapter", chunk.getChapter());
        data.put("clauseNo", chunk.getClauseNo());
        data.put("title", chunk.getTitle());
        data.put("content", chunk.getContent());
        data.put("applicableObject", chunk.getApplicableObject());
        data.put("effectiveDate", chunk.getEffectiveDate() == null ? null : chunk.getEffectiveDate().toString());
        return Result.ok(data);
    }

    @GetMapping("/retrieval/hybrid")
    @PreAuthorize("hasAuthority('kb:manage')")
    @Operation(summary = "混合召回：元数据预过滤 → 向量 TopN + BM25 TopN → RRF 融合 → 重排精排")
    public Result<HybridRetrievalResult> hybrid(
            @RequestParam String query,
            @RequestParam(required = false) Integer topK,
            @RequestParam(required = false) String academicYear,
            @RequestParam(required = false) String educationLevel,
            @RequestParam(required = false) String college,
            @RequestParam(required = false) String applicableObject) {
        RetrievalFilter filter = new RetrievalFilter(academicYear, educationLevel, college, applicableObject);
        return Result.ok(hybridRetrievalService.search(query, topK, filter));
    }
}
