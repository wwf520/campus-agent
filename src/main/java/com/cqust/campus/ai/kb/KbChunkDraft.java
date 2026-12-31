package com.cqust.campus.ai.kb;

import java.time.LocalDate;

/**
 * 条款切分草稿：文件—章节—条款三级结构 + 检索所需元数据。
 */
public record KbChunkDraft(
        String chapter,
        String clauseNo,
        String title,
        String content,
        String applicableObject,
        LocalDate effectiveDate) {
}
