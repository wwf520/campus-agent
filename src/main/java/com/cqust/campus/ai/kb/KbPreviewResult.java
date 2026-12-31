package com.cqust.campus.ai.kb;

import java.util.List;

/**
 * 知识库解析预览结果。
 */
public record KbPreviewResult(
        String fileName,
        int textLength,
        int chunkCount,
        List<KbChunkDraft> chunks) {
}
