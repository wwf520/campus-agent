package com.cqust.campus.ai.kb;

/**
 * 知识库入库结果：向量与 ES 索引的成功/失败计数用于重试提示。
 */
public record KbIngestResult(
        Long documentId,
        int chunkCount,
        int vectorSuccess,
        int vectorFailed,
        int esSuccess,
        int esFailed) {
}
