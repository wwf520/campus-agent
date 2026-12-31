package com.cqust.campus.controller;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.cqust.campus.common.api.ErrorCode;
import com.cqust.campus.common.api.Result;
import com.cqust.campus.common.exception.BusinessException;
import com.cqust.campus.domain.entity.KbChunk;
import com.cqust.campus.domain.entity.KbDocument;
import com.cqust.campus.mapper.KbChunkMapper;
import com.cqust.campus.mapper.KbDocumentMapper;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 政策知识库浏览（P4-06）：用户端只读——生效文档目录与条款原文（引用定位锚点）。
 */
@RestController
@RequestMapping("/api/v1/kb/browse")
@Tag(name = "知识库")
public class KbBrowseController {

    private final KbDocumentMapper documentMapper;
    private final KbChunkMapper chunkMapper;

    public KbBrowseController(KbDocumentMapper documentMapper, KbChunkMapper chunkMapper) {
        this.documentMapper = documentMapper;
        this.chunkMapper = chunkMapper;
    }

    @GetMapping("/documents")
    @Operation(summary = "生效政策文件目录（分页，按标题/文号搜索）")
    public Result<Page<Map<String, Object>>> documents(
            @RequestParam(defaultValue = "1") long page,
            @RequestParam(defaultValue = "10") long size,
            @RequestParam(required = false) String keyword) {
        Page<KbDocument> result = documentMapper.selectPage(
                new Page<>(Math.max(page, 1), Math.min(Math.max(size, 1), 50)),
                new QueryWrapper<KbDocument>()
                        .eq("status", 1)
                        .and(keyword != null && !keyword.isBlank(),
                                wrapper -> wrapper.like("title", keyword.trim())
                                        .or().like("doc_no", keyword.trim()))
                        .orderByDesc("id"));
        Page<Map<String, Object>> view = new Page<>(result.getCurrent(), result.getSize(), result.getTotal());
        view.setRecords(result.getRecords().stream().map(this::documentView).toList());
        return Result.ok(view);
    }

    @GetMapping("/documents/{id}/chunks")
    @Operation(summary = "文件条款原文（仅生效文件，按章节条款顺序）")
    public Result<Map<String, Object>> chunks(@PathVariable Long id) {
        KbDocument document = documentMapper.selectById(id);
        if (document == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "文件不存在：" + id);
        }
        if (document.getStatus() == null || document.getStatus() != 1) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "该文件未生效或已下线");
        }
        List<KbChunk> chunks = chunkMapper.selectList(new QueryWrapper<KbChunk>()
                .eq("document_id", id)
                .eq("status", 1)
                .orderByAsc("id"));
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("document", documentView(document));
        view.put("chunks", chunks.stream().map(chunk -> {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", chunk.getId());
            item.put("chapter", chunk.getChapter());
            item.put("clauseNo", chunk.getClauseNo());
            item.put("title", chunk.getTitle());
            item.put("content", chunk.getContent());
            item.put("applicableObject", chunk.getApplicableObject());
            item.put("effectiveDate", chunk.getEffectiveDate());
            return item;
        }).toList());
        return Result.ok(view);
    }

    private Map<String, Object> documentView(KbDocument document) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("id", document.getId());
        item.put("title", document.getTitle());
        item.put("docNo", document.getDocNo());
        item.put("category", document.getCategory());
        item.put("academicYear", document.getAcademicYear());
        item.put("educationLevel", document.getEducationLevel());
        item.put("college", document.getCollege());
        item.put("applicableObject", document.getApplicableObject());
        item.put("effectiveDate", document.getEffectiveDate());
        item.put("chunkCount", document.getChunkCount());
        return item;
    }
}
