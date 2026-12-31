package com.cqust.campus.ai.kb;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 条款切分器单元测试：文件—章节—条款与元数据完整性。
 */
class ClauseChunkerTest {

    private final ClauseChunker chunker = new ClauseChunker();

    private static final String SAMPLE = """
            明德大学国家助学金评审办法（2026 年修订）
            第一章 总则
            第一条 为规范我校国家助学金评审工作，确保资助政策公平、公正、公开实施，制定本办法。
            第二条 国家助学金用于资助家庭经济困难的全日制本专科在校学生，帮助其顺利完成学业。
            第二章 申请条件
            第三条 申请对象：全日制本专科在校学生。本办法自2026年9月1日起施行。
            """;

    @Test
    void splitsChapterAndClauseWithMetadata() {
        List<KbChunkDraft> chunks = chunker.chunk(SAMPLE);

        assertEquals(4, chunks.size());
        assertEquals("文件前言", chunks.get(0).title());
        assertNull(chunks.get(0).clauseNo());

        KbChunkDraft first = chunks.get(1);
        assertEquals("第一章 总则", first.chapter());
        assertEquals("第一条", first.clauseNo());
        assertTrue(first.content().contains("制定本办法"));

        KbChunkDraft third = chunks.get(3);
        assertEquals("第二章 申请条件", third.chapter());
        assertEquals("第三条", third.clauseNo());
        assertEquals("全日制本专科在校学生", third.applicableObject());
        assertEquals(LocalDate.of(2026, 9, 1), third.effectiveDate());
    }

    @Test
    void blankTextReturnsEmptyList() {
        assertTrue(chunker.chunk(null).isEmpty());
        assertTrue(chunker.chunk("   ").isEmpty());
    }
}
