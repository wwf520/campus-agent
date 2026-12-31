package com.cqust.campus.ai.retrieval;

import java.util.List;

/** 重排模型客户端：按 query 对候选文档重新打分。 */
public interface RerankClient {

    /** 返回按相关性降序的候选；未配置或调用失败时返回空列表，由调用方回退 RRF 顺序。 */
    List<RerankResult> rerank(String query, List<String> documents, int topN);

    record RerankResult(int index, double score) {
    }
}
