package com.cqust.campus.ai.retrieval;

import java.util.List;

/** P1-11 检索基线报告：批次号、用例数、k 值与各方案指标。 */
public record RetrievalEvalReport(
        String batchNo,
        int caseCount,
        int k,
        String evaluatedAt,
        List<EvalSchemeResult> strategies,
        List<EvalCaseDetail> cases) {
}
