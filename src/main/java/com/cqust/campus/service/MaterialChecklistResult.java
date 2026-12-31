package com.cqust.campus.service;

import java.util.List;
import java.util.Map;

/**
 * 个性化材料清单结果：身份画像、免提交归集统计与逐项状态。
 */
public record MaterialChecklistResult(
        long itemId,
        String itemName,
        Map<String, Object> profile,
        List<MaterialChecklistItem> items,
        int requiredTotal,
        int autoCollected,
        int todo,
        int progressPercent) {
}
