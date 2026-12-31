package com.cqust.campus.ai.kb;

/** pgvector 余弦相似命中，score = 1 - 余弦距离，越大越相似。 */
public record VectorHit(long chunkId, long documentId, String content, double score) {
}
