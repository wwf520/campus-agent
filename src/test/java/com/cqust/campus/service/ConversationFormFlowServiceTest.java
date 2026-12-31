package com.cqust.campus.service;

import com.cqust.campus.ai.slots.FormFieldExtractor;
import com.cqust.campus.ai.slots.SlotResult;
import com.cqust.campus.domain.entity.BizItem;
import com.cqust.campus.mapper.BizItemMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentMatchers;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 对话式办理状态机测试：显式命中合并槽位并抽取表单字段、无命中时续填待补全草稿、抽取不到则放行普通问答。
 */
@ExtendWith(MockitoExtension.class)
class ConversationFormFlowServiceTest {

    @Mock
    private ConversationFormDraftService draftService;
    @Mock
    private FormFieldExtractor fieldExtractor;
    @Mock
    private BizItemMapper itemMapper;

    private ConversationFormFlowService service;

    @BeforeEach
    void setUp() {
        service = new ConversationFormFlowService(draftService, fieldExtractor, itemMapper);
    }

    private BizItem item() {
        BizItem item = new BizItem();
        item.setId(1L);
        item.setItemCode("NATIONAL_GRANT");
        item.setItemName("国家助学金申请");
        item.setStatus(1);
        return item;
    }

    private Map<String, Object> view(List<String> missingFields, int fieldCount) {
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("name", "李文锐");
        Map<String, Object> formDraft = new LinkedHashMap<>();
        formDraft.put("fieldCount", fieldCount);
        formDraft.put("missingCount", missingFields.size());
        formDraft.put("missingFields", missingFields);
        formDraft.put("ready", missingFields.isEmpty());
        formDraft.put("path", "/form?itemId=1&sessionId=9");
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("itemId", 1L);
        view.put("itemCode", "NATIONAL_GRANT");
        view.put("itemName", "国家助学金申请");
        view.put("values", values);
        view.put("missingFields", missingFields);
        view.put("fieldCount", fieldCount);
        view.put("missingCount", missingFields.size());
        view.put("ready", missingFields.isEmpty());
        view.put("path", "/form?itemId=1&sessionId=9");
        view.put("formDraft", formDraft);
        return view;
    }

    private List<Map<String, Object>> defs(String... keysAndLabels) {
        List<Map<String, Object>> defs = new java.util.ArrayList<>();
        for (int i = 0; i + 1 < keysAndLabels.length; i += 2) {
            Map<String, Object> def = new LinkedHashMap<>();
            def.put("key", keysAndLabels[i]);
            def.put("label", keysAndLabels[i + 1]);
            def.put("type", "text");
            def.put("options", List.of());
            defs.add(def);
        }
        return defs;
    }

    @Test
    void applyForItemMergesSlotsAndExtractsMissingFields() {
        BizItem item = item();
        Map<String, Object> baseLink = new LinkedHashMap<>();
        baseLink.put("itemId", 1L);
        baseLink.put("itemCode", "NATIONAL_GRANT");
        baseLink.put("itemName", "国家助学金申请");
        Map<String, Object> view1 = view(List.of("联系电话", "申请理由"), 7);
        Map<String, Object> view2 = view(List.of("申请理由"), 8);
        when(itemMapper.selectById(1L)).thenReturn(item);
        when(draftService.splitDates(anyMap())).thenAnswer(invocation -> invocation.getArgument(0));
        when(draftService.fill(eq(2L), eq(9L), eq(item), anyMap(),
                ArgumentMatchers.<String>isNull(), ArgumentMatchers.<List<String>>isNull()))
                .thenReturn(view1, view2);
        when(draftService.values(view1)).thenReturn(new LinkedHashMap<>(Map.of("name", "李文锐")));
        when(draftService.missingFieldDefs(eq(2L), eq(1L), anyMap()))
                .thenReturn(defs("phone", "联系电话", "reason", "申请理由"));
        when(fieldExtractor.extract(any(), eq(defs("phone", "联系电话", "reason", "申请理由"))))
                .thenReturn(new LinkedHashMap<>(Map.of("phone", "13800001111")));

        ConversationFormFlowService.FlowResult result = service.applyForItem(2L, 9L, baseLink,
                new SlotResult("2023级", "计算机学院", null, null, null, null, List.of()),
                "我电话 13800001111");

        assertFalse(result.ready());
        assertEquals(List.of("联系电话"), result.newFields());
        assertEquals("/form?itemId=1&sessionId=9", result.link().get("path"));
        assertEquals("/materials?itemId=1", result.link().get("materialsPath"));
        assertTrue(result.link().containsKey("formDraft"));
        assertEquals(1L, result.link().get("itemId"));
    }

    @Test
    void continuePendingExtractsAndMergesUntilReady() {
        BizItem item = item();
        Map<String, Object> view1 = view(List.of("申请理由"), 8);
        Map<String, Object> view2 = view(List.of(), 9);
        when(draftService.latestPending(9L)).thenReturn(new LinkedHashMap<>(view1));
        when(draftService.view(anyMap())).thenReturn(view1);
        when(itemMapper.selectById(1L)).thenReturn(item);
        when(draftService.values(view1)).thenReturn(new LinkedHashMap<>(Map.of("name", "李文锐")));
        when(draftService.missingFieldDefs(eq(2L), eq(1L), anyMap()))
                .thenReturn(defs("reason", "申请理由"));
        when(fieldExtractor.extract(eq("家里今年遭受洪灾，父母务农收入锐减"), eq(defs("reason", "申请理由"))))
                .thenReturn(new LinkedHashMap<>(Map.of("reason", "家里今年遭受洪灾，父母务农收入锐减")));
        when(draftService.fill(eq(2L), eq(9L), eq(item), anyMap(),
                ArgumentMatchers.<String>isNull(), ArgumentMatchers.<List<String>>isNull()))
                .thenReturn(view2);

        ConversationFormFlowService.FlowResult result = service.continuePending(2L, 9L,
                "家里今年遭受洪灾，父母务农收入锐减");

        assertTrue(result.ready());
        assertEquals(List.of("申请理由"), result.newFields());
        assertEquals("/form?itemId=1&sessionId=9", result.link().get("path"));
    }

    @Test
    void continuePendingReturnsNullWhenNothingExtracted() {
        BizItem item = item();
        Map<String, Object> view1 = view(List.of("申请理由"), 8);
        when(draftService.latestPending(9L)).thenReturn(new LinkedHashMap<>(view1));
        when(draftService.view(anyMap())).thenReturn(view1);
        when(itemMapper.selectById(1L)).thenReturn(item);
        when(draftService.values(view1)).thenReturn(new LinkedHashMap<>(Map.of("name", "李文锐")));
        when(draftService.missingFieldDefs(eq(2L), eq(1L), anyMap()))
                .thenReturn(defs("reason", "申请理由"));
        when(fieldExtractor.extract(any(), any())).thenReturn(new LinkedHashMap<>());

        ConversationFormFlowService.FlowResult result = service.continuePending(2L, 9L, "今天天气怎么样");

        assertNull(result);
        verify(fieldExtractor).extract(any(), any());
    }

    @Test
    void continuePendingReturnsNullWhenNoPendingDraft() {
        when(draftService.latestPending(9L)).thenReturn(null);

        assertNull(service.continuePending(2L, 9L, "随便说一句"));
    }
}
