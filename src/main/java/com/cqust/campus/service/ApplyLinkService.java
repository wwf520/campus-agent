package com.cqust.campus.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.cqust.campus.domain.entity.BizItem;
import com.cqust.campus.mapper.BizItemMapper;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 申请跳转（轻量）：问题命中在办事项时，给前端下发“去申请”按钮数据，
 * 跳转材料清单页（/materials?itemId=）进入办理链路。
 */
@Service
public class ApplyLinkService {

    private final BizItemMapper itemMapper;

    public ApplyLinkService(BizItemMapper itemMapper) {
        this.itemMapper = itemMapper;
    }

    /**
     * 按事项名/匹配关键词判断用户问题是否对应可办事项；命中返回跳转信息，否则 null。
     */
    public Map<String, Object> match(String question) {
        if (question == null || question.isBlank()) {
            return null;
        }
        List<BizItem> items = itemMapper.selectList(new QueryWrapper<BizItem>()
                .eq("status", 1)
                .orderByAsc("sort_no"));
        for (BizItem item : items) {
            if (!matches(item, question)) {
                continue;
            }
            Map<String, Object> link = new LinkedHashMap<>();
            link.put("itemId", item.getId());
            link.put("itemName", item.getItemName());
            link.put("itemCode", item.getItemCode());
            link.put("path", "/materials?itemId=" + item.getId());
            return link;
        }
        return null;
    }

    private boolean matches(BizItem item, String question) {
        if (item.getItemName() != null
                && (question.contains(item.getItemName())
                || question.contains(item.getItemName().replace("申请", "")))) {
            return true;
        }
        if (item.getMatchKeywords() != null) {
            for (String keyword : item.getMatchKeywords().split("[,，、]")) {
                String trimmed = keyword.trim();
                if (trimmed.length() >= 2 && question.contains(trimmed)) {
                    return true;
                }
            }
        }
        return false;
    }
}
