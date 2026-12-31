package com.cqust.campus.ai.retrieval;

/**
 * 混合检索命中：vectorRank/bm25Rank 为 0 表示该路未召回；
 * rerankScore 为 null 表示未执行或未启用重排。
 */
public record HybridHit(
        long chunkId,
        long documentId,
        String chapter,
        String clauseNo,
        String title,
        String applicableObject,
        String content,
        int vectorRank,
        int bm25Rank,
        double vectorScore,
        double bm25Score,
        double rrfScore,
        Double rerankScore,
        int rank) {
}
