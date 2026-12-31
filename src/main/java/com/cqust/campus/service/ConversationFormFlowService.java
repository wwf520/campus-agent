package com.cqust.campus.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.cqust.campus.ai.slots.FormFieldExtractor;
import com.cqust.campus.ai.slots.SlotResult;
import com.cqust.campus.domain.entity.BizItem;
import com.cqust.campus.mapper.BizItemMapper;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 对话式办理状态机：显式命中事项 → 合并固定槽位并抽取表单字段写入会话草稿；
 * 后续轮次若未显式提事项，则把用户回答继续抽取进最近未完成草稿，直到必填项齐全交由表单页确认提交。
 */
@Service
public class ConversationFormFlowService {

    private final ConversationFormDraftService draftService;
    private final FormFieldExtractor fieldExtractor;
    private final BizItemMapper itemMapper;

    public ConversationFormFlowService(ConversationFormDraftService draftService,
                                       FormFieldExtractor fieldExtractor,
                                       BizItemMapper itemMapper) {
        this.draftService = draftService;
        this.fieldExtractor = fieldExtractor;
        this.itemMapper = itemMapper;
    }

    /**
     * @param link         apply_link 数据（含 itemId/itemCode/itemName）
     * @param draftView    最新草稿视图（values/missingFields/fieldCount/missingCount/ready/formDraft/path）
     * @param newFields    本轮从用户回答中抽取并写入的字段中文名
     * @param ready        必填项是否已齐全
     */
    public record FlowResult(Map<String, Object> link, Map<String, Object> draftView,
                             List<String> newFields, boolean ready) {
    }

    /**
     * 本轮显式命中事项：先合并槽位提取结果（年级/学院/困难等级/请假类型/起止时间），
     * 再从用户这句话中按表单 schema 抽取缺失必填字段。
     */
    public FlowResult applyForItem(long userId, long sessionId, Map<String, Object> baseLink,
                                   SlotResult slots, String question) {
        BizItem item = findItem(baseLink);
        if (item == null) {
            return null;
        }
        Map<String, String> slotMap = new LinkedHashMap<>();
        if (slots != null) {
            putIfPresent(slotMap, "grade", slots.grade());
            putIfPresent(slotMap, "college", slots.college());
            putIfPresent(slotMap, "difficultyLevel", slots.difficultyLevel());
            putIfPresent(slotMap, "enrollmentStatus", slots.enrollmentStatus());
            putIfPresent(slotMap, "leaveType", slots.leaveType());
            putIfPresent(slotMap, "timeRange", slots.timeRange());
        }
        Map<String, Object> view = draftService.fill(userId, sessionId, item,
                draftService.splitDates(slotMap), null, null);
        return extractAndView(userId, sessionId, item, view, question);
    }

    /**
     * 本轮未显式提事项：尝试把用户回答抽取进最近未完成草稿；没有抽取到任何字段时返回 null（不介入普通问答）。
     */
    public FlowResult continuePending(long userId, long sessionId, String question) {
        Map<String, Object> pendingRaw = draftService.latestPending(sessionId);
        if (pendingRaw == null) {
            return null;
        }
        Map<String, Object> pendingView = draftService.view(pendingRaw);
        BizItem item = findItem(pendingView);
        if (item == null) {
            return null;
        }
        List<Map<String, Object>> defs = draftService.missingFieldDefs(userId, item.getId(),
                draftService.values(pendingView));
        Map<String, String> extracted = fieldExtractor.extract(question, defs);
        if (extracted.isEmpty()) {
            return null;
        }
        List<String> newFields = labelsOf(defs, extracted);
        Map<String, Object> view = draftService.fill(userId, sessionId, item, extracted, null, null);
        return new FlowResult(buildLink(item, view), view, newFields, Boolean.TRUE.equals(view.get("ready")));
    }

    private FlowResult extractAndView(long userId, long sessionId, BizItem item,
                                      Map<String, Object> view, String question) {
        List<Map<String, Object>> defs = draftService.missingFieldDefs(userId, item.getId(),
                draftService.values(view));
        Map<String, String> extracted = fieldExtractor.extract(question, defs);
        List<String> newFields = labelsOf(defs, extracted);
        if (!extracted.isEmpty()) {
            view = draftService.fill(userId, sessionId, item, extracted, null, null);
        }
        return new FlowResult(buildLink(item, view), view, newFields, Boolean.TRUE.equals(view.get("ready")));
    }

    private List<String> labelsOf(List<Map<String, Object>> defs, Map<String, String> extracted) {
        List<String> labels = new ArrayList<>();
        for (Map<String, Object> def : defs) {
            if (extracted.containsKey(String.valueOf(def.get("key")))) {
                labels.add(String.valueOf(def.get("label")));
            }
        }
        return labels;
    }

    private Map<String, Object> buildLink(BizItem item, Map<String, Object> view) {
        Map<String, Object> link = new LinkedHashMap<>();
        link.put("itemId", item.getId());
        link.put("itemName", item.getItemName());
        link.put("itemCode", item.getItemCode());
        Object path = view.get("path");
        link.put("path", path != null ? path : "/materials?itemId=" + item.getId());
        link.put("materialsPath", "/materials?itemId=" + item.getId());
        link.put("formDraft", view.get("formDraft"));
        return link;
    }

    private BizItem findItem(Map<String, Object> source) {
        if (source == null) {
            return null;
        }
        BizItem item = null;
        Long itemId = asLong(source.get("itemId"));
        if (itemId != null) {
            item = itemMapper.selectById(itemId);
        }
        if (item == null && source.get("itemCode") instanceof String code && !code.isBlank()) {
            item = itemMapper.selectOne(new QueryWrapper<BizItem>()
                    .eq("item_code", code.trim()).last("limit 1"));
        }
        if (item == null || item.getStatus() == null || item.getStatus() != 1) {
            return null;
        }
        return item;
    }

    private Long asLong(Object raw) {
        if (raw instanceof Number number) {
            return number.longValue();
        }
        if (raw instanceof String text && !text.isBlank()) {
            try {
                return Long.parseLong(text.trim());
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    private void putIfPresent(Map<String, String> target, String key, String value) {
        if (value != null && !value.isBlank()) {
            target.put(key, value);
        }
    }
}
