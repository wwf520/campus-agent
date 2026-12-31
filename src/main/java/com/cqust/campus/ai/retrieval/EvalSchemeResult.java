package com.cqust.campus.ai.retrieval;

/** 单方案检索评测汇总：Recall@1/3/K、MRR 与平均耗时。 */
public record EvalSchemeResult(
        String scheme,
        double recallAt1,
        double recallAt3,
        double recallAtK,
        double mrr,
        double avgLatencyMs) {
}
