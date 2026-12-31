package com.cqust.campus.ai.kb;

import java.time.LocalDate;

/**
 * 知识库入库命令（文件元数据）。
 */
public record KbIngestCommand(
        String title,
        String docNo,
        String category,
        String academicYear,
        String educationLevel,
        String college,
        String applicableObject,
        Long sourceOrgId,
        LocalDate effectiveDate,
        LocalDate expireDate,
        String version) {
}
