package com.cqust.campus.service;

import com.cqust.campus.ai.kb.ClauseChunker;
import com.cqust.campus.ai.kb.DocumentExtractor;
import com.cqust.campus.ai.kb.KbChunkDraft;
import com.cqust.campus.ai.kb.KbPreviewResult;
import com.cqust.campus.common.api.ErrorCode;
import com.cqust.campus.common.exception.BusinessException;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 知识库入库预览：解析 → 条款切分（不入库），供管理端确认切分结果后再审核生效。
 */
@Service
public class KbPreviewService {

    private static final Set<String> ALLOWED_EXTENSIONS =
            Set.of(".pdf", ".doc", ".docx", ".html", ".htm", ".txt", ".md");

    private final DocumentExtractor documentExtractor;
    private final ClauseChunker clauseChunker;

    public KbPreviewService(DocumentExtractor documentExtractor, ClauseChunker clauseChunker) {
        this.documentExtractor = documentExtractor;
        this.clauseChunker = clauseChunker;
    }

    public KbPreviewResult preview(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "请上传政策文件");
        }
        String fileName = file.getOriginalFilename() == null ? "未命名文件" : file.getOriginalFilename();
        String lowerName = fileName.toLowerCase(Locale.ROOT);
        boolean allowed = ALLOWED_EXTENSIONS.stream().anyMatch(lowerName::endsWith);
        if (!allowed) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "仅支持 PDF / Word / HTML / TXT / MD 文件");
        }

        String text;
        try (InputStream inputStream = file.getInputStream()) {
            text = documentExtractor.extract(inputStream);
        } catch (IOException e) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "文件读取失败：" + e.getMessage());
        } catch (Exception e) {
            throw new BusinessException(ErrorCode.SYSTEM_ERROR, "文档解析失败：" + e.getMessage());
        }

        List<KbChunkDraft> chunks = clauseChunker.chunk(text);
        return new KbPreviewResult(fileName, text.length(), chunks.size(), chunks);
    }
}
