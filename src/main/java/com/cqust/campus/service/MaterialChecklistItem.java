package com.cqust.campus.service;

/**
 * 个性化材料清单单项：autoCollected=true 表示系统已归集、无需学生提交；
 * offlinePaper=true 表示需线下提交纸质材料，由辅导员确认是否已提交；
 * needUpload=true 表示需上传电子佐证材料（存本地/对象存储，审批页可查看下载）。
 */
public record MaterialChecklistItem(
        long materialId,
        String name,
        int copies,
        String obtainWay,
        boolean needSeal,
        boolean required,
        boolean autoCollected,
        String status,
        String source,
        String note,
        boolean offlinePaper,
        boolean needUpload) {
}
