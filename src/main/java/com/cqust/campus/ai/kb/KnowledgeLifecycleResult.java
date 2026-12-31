package com.cqust.campus.ai.kb;

import java.util.List;

/** 文档生命周期操作结果：生效/失效、被替换的旧版本及索引状态。 */
public record KnowledgeLifecycleResult(
        long documentId,
        String status,
        List<Long> offlinedDocumentIds,
        int chunkCount,
        int embeddingWritten,
        int embeddingFailed,
        int esIndexed) {
}
