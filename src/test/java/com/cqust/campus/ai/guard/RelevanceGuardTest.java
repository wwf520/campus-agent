package com.cqust.campus.ai.guard;

import com.cqust.campus.ai.retrieval.HybridHit;
import com.cqust.campus.ai.retrieval.HybridRetrievalResult;
import com.cqust.campus.ai.retrieval.RetrievalFilter;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 拒答闸门单测：相关性阈值、空召回、工具旁路、非受管意图与问候旁路。
 */
class RelevanceGuardTest {

    private final RelevanceGuard guard = new RelevanceGuard(new GuardProperties());

    private HybridHit hit(Double rerankScore, double vectorScore, double bm25Score) {
        return new HybridHit(1L, 3L, null, "第三条", null, null, "内容",
                1, 1, vectorScore, bm25Score, 0.03, rerankScore, 1);
    }

    private HybridRetrievalResult result(HybridHit... hits) {
        return new HybridRetrievalResult("q", 20, hits.length, 0,
                RetrievalFilter.EMPTY, true, List.of(hits));
    }

    @Test
    void relevantRerankScorePasses() {
        GuardDecision decision = guard.evaluate("POLICY_QA", false,
                result(hit(0.16, 0.7, 5.0)), "助学金条件");

        assertFalse(decision.refuse());
    }

    @Test
    void lowRerankScoreRefused() {
        GuardDecision decision = guard.evaluate("POLICY_QA", false,
                result(hit(0.01, 0.9, 8.0)), "食堂几点开门");

        assertTrue(decision.refuse());
        assertTrue(decision.reason().equals("low_relevance"));
    }

    @Test
    void emptyRetrievalRefused() {
        GuardDecision decision = guard.evaluate("POLICY_QA", false, result(), "助学贷款利息");

        assertTrue(decision.refuse());
        assertTrue(decision.reason().equals("empty_retrieval"));
    }

    @Test
    void toolResultsBypassGuard() {
        GuardDecision decision = guard.evaluate("POLICY_QA", true,
                result(hit(0.01, 0.2, 1.0)), "我的申请进度");

        assertFalse(decision.refuse());
    }

    @Test
    void nonGuardedIntentAllowed() {
        GuardDecision decision = guard.evaluate("PROGRESS_QUERY", false,
                result(hit(0.01, 0.2, 1.0)), "进度查询");

        assertFalse(decision.refuse());
    }

    @Test
    void greetingAllowedEvenWithWeakRetrieval() {
        GuardDecision decision = guard.evaluate("OTHER", false,
                result(hit(0.01, 0.2, 1.0)), "你好，你能做什么");

        assertFalse(decision.refuse());
    }

    @Test
    void withoutRerankUsesVectorOrBm25Thresholds() {
        assertTrue(guard.evaluate("POLICY_QA", false,
                result(hit(null, 0.2, 1.0)), "无关问题").refuse());
        assertFalse(guard.evaluate("POLICY_QA", false,
                result(hit(null, 0.4, 0.0)), "相关问题").refuse());
    }
}
