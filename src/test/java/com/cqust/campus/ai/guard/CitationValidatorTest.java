package com.cqust.campus.ai.guard;

import com.cqust.campus.ai.retrieval.HybridHit;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 引用校验单测：有效引用、无依据引用与无引用场景。
 */
class CitationValidatorTest {

    private final CitationValidator validator = new CitationValidator();

    private HybridHit hit(String clauseNo) {
        return new HybridHit(1L, 3L, null, clauseNo, null, null, "内容",
                1, 1, 0.9, 5.0, 0.03, null, 1);
    }

    @Test
    void separatesValidAndInvalidCitations() {
        CitationCheck check = validator.validate(
                "分为三档 [第三条]，详见 [第九条] 与文件 [前言]。",
                List.of(hit("第三条"), hit(null)));

        assertEquals(List.of("第三条", "前言"), check.valid());
        assertEquals(List.of("第九条"), check.invalid());
    }

    @Test
    void noCitationsProducesEmptyCheck() {
        CitationCheck check = validator.validate("没有任何引用的一句话。", List.of(hit("第三条")));

        assertTrue(check.cited().isEmpty());
        assertTrue(check.valid().isEmpty());
        assertTrue(check.invalid().isEmpty());
    }

    @Test
    void nullAnswerIsSafe() {
        CitationCheck check = validator.validate(null, List.of());

        assertTrue(check.cited().isEmpty());
        assertTrue(check.invalid().isEmpty());
    }
}
