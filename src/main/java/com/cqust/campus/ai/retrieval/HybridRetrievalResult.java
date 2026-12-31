package com.cqust.campus.ai.retrieval;

import java.util.List;

/** 混合检索结果：两路召回规模、生效的元数据过滤、是否重排与最终条款列表。 */
public record HybridRetrievalResult(
        String query,
        int recallSize,
        int vectorHitCount,
        int bm25HitCount,
        RetrievalFilter filter,
        boolean rerankApplied,
        List<HybridHit> hits) {
}
