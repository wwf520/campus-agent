package com.cqust.campus.ai.slots;

import java.util.List;

/**
 * P2-06 六类槽位：年级、学院、困难等级、请假类型、起止时间、学籍状态；
 * missing 为当前意图下仍需追问的槽位中文名。
 */
public record SlotResult(
        String grade,
        String college,
        String difficultyLevel,
        String leaveType,
        String timeRange,
        String enrollmentStatus,
        List<String> missing) {
}
