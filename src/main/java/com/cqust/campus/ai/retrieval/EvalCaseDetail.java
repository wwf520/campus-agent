package com.cqust.campus.ai.retrieval;

import java.util.Map;
import java.util.Set;

/** 单用例明细：期望条款与各方案首个相关条款名次（null=未命中）。 */
public record EvalCaseDetail(
        long caseId,
        String question,
        Set<Long> expectedChunkIds,
        Map<String, Integer> firstRelevantRanks) {
}
