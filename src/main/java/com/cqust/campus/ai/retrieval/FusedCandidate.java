package com.cqust.campus.ai.retrieval;

/** RRF 融合候选：名次从 1 开始，0 表示该路未召回。 */
public record FusedCandidate(long chunkId, int vectorRank, int bm25Rank, double rrfScore) {
}
