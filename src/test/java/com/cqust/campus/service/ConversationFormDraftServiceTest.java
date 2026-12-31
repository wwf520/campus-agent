package com.cqust.campus.service;

import com.cqust.campus.domain.entity.BizItem;
import com.cqust.campus.mapper.BizItemMapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.HashOperations;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 会话表单草稿测试：槽位合并、对话填充字段标记、缺失项计算、起止日期拆分与已备材料合并。
 */
@ExtendWith(MockitoExtension.class)
class ConversationFormDraftServiceTest {

    @Mock
    private BizItemMapper itemMapper;
    @Mock
    private FormSchemaService formSchemaService;
    @Mock
    private StringRedisTemplate redisTemplate;
    @Mock
    private HashOperations<String, Object, Object> hashOps;

    private final ObjectMapper objectMapper = new ObjectMapper();
    private ConversationFormDraftService service;

    @BeforeEach
    void setUp() {
        service = new ConversationFormDraftService(itemMapper, formSchemaService, redisTemplate, objectMapper);
        lenient().when(redisTemplate.opsForHash()).thenReturn(hashOps);
    }

    private BizItem leaveItem() {
        BizItem item = new BizItem();
        item.setId(2L);
        item.setItemCode("LEAVE_APPLY");
        item.setItemName("学生请假办理");
        item.setStatus(1);
        return item;
    }

    private Map<String, Object> field(String key, String label, String type, boolean required, boolean readonly,
                                      String prefillValue) {
        Map<String, Object> field = new LinkedHashMap<>();
        field.put("key", key);
        field.put("label", label);
        field.put("type", type);
        field.put("required", required);
        field.put("readonly", readonly);
        field.put("prefillValue", prefillValue);
        return field;
    }

    private Map<String, Object> leaveForm() {
        Map<String, Object> form = new LinkedHashMap<>();
        form.put("fields", List.of(
                field("name", "姓名", "text", false, true, "张三"),
                field("leaveType", "请假类型", "select", true, false, null),
                field("startDate", "开始日期", "date", true, false, null),
                field("endDate", "结束日期", "date", true, false, null),
                field("reason", "请假理由", "textarea", true, false, null),
                field("emergencyPhone", "紧急联系人电话", "phonenum", true, false, null)));
        return form;
    }

    @Test
    void splitDatesSupportsYearlessAndFullDates() {
        ConversationFormDraftService plain =
                new ConversationFormDraftService(itemMapper, formSchemaService, redisTemplate, objectMapper);
        int year = LocalDate.now().getYear();

        Map<String, String> yearless = plain.splitDates(
                new LinkedHashMap<>(Map.of("timeRange", "12月20日至12月22日")));
        assertEquals(year + "-12-20", yearless.get("startDate"));
        assertEquals(year + "-12-22", yearless.get("endDate"));

        Map<String, String> full = plain.splitDates(
                new LinkedHashMap<>(Map.of("timeRange", "2026年1月5日至2026年1月8日")));
        assertEquals("2026-01-05", full.get("startDate"));
        assertEquals("2026-01-08", full.get("endDate"));

        Map<String, String> invalid = plain.splitDates(
                new LinkedHashMap<>(Map.of("timeRange", "2月30日至2月31日")));
        assertNull(invalid.get("startDate"));
        assertNull(invalid.get("endDate"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void fillMergesSlotsAndTracksChatFilledKeys() {
        when(formSchemaService.buildForm(2L, 2L)).thenReturn(leaveForm());
        when(hashOps.get("chat:form-draft:5", "2")).thenReturn(null);
        Map<String, String> slots = new LinkedHashMap<>();
        slots.put("leaveType", "病假");
        slots.put("startDate", "2026-12-20");
        slots.put("endDate", "2026-12-22");

        Map<String, Object> view = service.fill(2L, 5L, leaveItem(), slots, null, null);

        assertEquals(4, view.get("fieldCount"));
        assertEquals(2, view.get("missingCount"));
        assertEquals("/form?itemId=2&sessionId=5", view.get("path"));
        assertEquals(Boolean.FALSE, view.get("ready"));
        List<String> missing = (List<String>) view.get("missingFields");
        assertTrue(missing.contains("请假理由"));
        assertTrue(missing.contains("紧急联系人电话"));
        List<String> chatKeys = (List<String>) view.get("chatFilledKeys");
        assertTrue(chatKeys.containsAll(List.of("leaveType", "startDate", "endDate")));
        assertFalse(chatKeys.contains("name"));
        Map<String, String> values = (Map<String, String>) view.get("values");
        assertEquals("病假", values.get("leaveType"));
        assertEquals("张三", values.get("name"));
        Map<String, Object> formDraft = (Map<String, Object>) view.get("formDraft");
        assertEquals(4, formDraft.get("fieldCount"));
        assertTrue(((List<String>) formDraft.get("missingFields")).contains("请假理由"));

        ArgumentCaptor<String> saved = ArgumentCaptor.forClass(String.class);
        verify(hashOps).put(eq("chat:form-draft:5"), eq("2"), saved.capture());
        verify(redisTemplate).expire(eq("chat:form-draft:5"), any(Duration.class));
        assertTrue(saved.getValue().contains("\"leaveType\":\"病假\""));
        assertTrue(saved.getValue().contains("chatFilledKeys"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void fillKeepsPreviousValuesAndMergesProvidedMaterials() {
        when(formSchemaService.buildForm(2L, 2L)).thenReturn(leaveForm());
        String stored = "{\"sessionId\":5,\"itemId\":2,\"itemCode\":\"LEAVE_APPLY\",\"itemName\":\"学生请假办理\","
                + "\"values\":{\"name\":\"张三\",\"leaveType\":\"事假\",\"startDate\":\"2026-12-01\","
                + "\"reason\":\"家中有事需要请假三天\"},\"missingFields\":[\"结束日期\"],"
                + "\"chatFilledKeys\":[\"leaveType\",\"startDate\",\"reason\"],\"providedMaterials\":[\"请假条\"]}";
        when(hashOps.get("chat:form-draft:5", "2")).thenReturn(stored);
        Map<String, String> slots = new LinkedHashMap<>();
        slots.put("leaveType", "病假");
        slots.put("endDate", "2026-12-05");

        Map<String, Object> view = service.fill(2L, 5L, leaveItem(), slots, null, List.of("家长知情书"));

        Map<String, String> values = (Map<String, String>) view.get("values");
        assertEquals("病假", values.get("leaveType"));
        assertEquals("家中有事需要请假三天", values.get("reason"));
        assertEquals("2026-12-05", values.get("endDate"));
        List<String> missing = (List<String>) view.get("missingFields");
        assertEquals(List.of("紧急联系人电话"), missing);
        List<String> chatKeys = (List<String>) view.get("chatFilledKeys");
        assertTrue(chatKeys.containsAll(List.of("leaveType", "startDate", "reason", "endDate")));
        List<String> materials = (List<String>) view.get("providedMaterials");
        assertTrue(materials.containsAll(List.of("请假条", "家长知情书")));
        assertFalse((Boolean) view.get("ready"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void fillAcceptsArbitrarySchemaFieldKeys() {
        when(formSchemaService.buildForm(2L, 2L)).thenReturn(leaveForm());
        when(hashOps.get("chat:form-draft:5", "2")).thenReturn(null);
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("leaveType", "病假");
        fields.put("startDate", "2026-12-20");
        fields.put("endDate", "2026-12-22");
        fields.put("reason", "感冒发热，需要休息治疗");
        fields.put("emergencyPhone", "13800001111");

        Map<String, Object> view = service.fill(2L, 5L, leaveItem(), fields, null, null);

        assertEquals(Boolean.TRUE, view.get("ready"));
        assertEquals(0, view.get("missingCount"));
        assertEquals(6, view.get("fieldCount"));
        List<String> chatKeys = (List<String>) view.get("chatFilledKeys");
        assertTrue(chatKeys.containsAll(List.of("leaveType", "startDate", "endDate", "reason", "emergencyPhone")));
        Map<String, String> values = (Map<String, String>) view.get("values");
        assertEquals("13800001111", values.get("emergencyPhone"));
    }

    @Test
    void latestPendingPicksLatestIncompleteDraft() {
        String complete = "{\"sessionId\":5,\"itemId\":1,\"missingFields\":[],\"updatedAt\":\"2026-12-15T12:00:00\"}";
        String olderIncomplete = "{\"sessionId\":5,\"itemId\":2,\"missingFields\":[\"请假理由\"],\"updatedAt\":\"2026-12-15T10:00:00\"}";
        String newerIncomplete = "{\"sessionId\":5,\"itemId\":3,\"missingFields\":[\"申请理由\"],\"updatedAt\":\"2026-12-15T11:00:00\"}";
        Map<Object, Object> entries = new LinkedHashMap<>();
        entries.put("1", complete);
        entries.put("2", olderIncomplete);
        entries.put("3", newerIncomplete);
        when(hashOps.entries("chat:form-draft:5")).thenReturn(entries);

        Map<String, Object> pending = service.latestPending(5L);

        assertEquals(3, ((Number) pending.get("itemId")).intValue());
    }

    @Test
    void latestPendingReturnsNullWhenNothingIncomplete() {
        when(hashOps.entries("chat:form-draft:5")).thenReturn(Map.of("1",
                "{\"sessionId\":5,\"itemId\":1,\"missingFields\":[],\"updatedAt\":\"2026-12-15T12:00:00\"}"));

        assertEquals(null, service.latestPending(5L));
    }

    @Test
    void missingFieldDefsExposesUnfilledRequiredFields() {
        when(formSchemaService.buildForm(2L, 2L)).thenReturn(leaveForm());
        Map<String, String> values = new LinkedHashMap<>();
        values.put("name", "张三");
        values.put("leaveType", "病假");
        values.put("startDate", "2026-12-20");
        values.put("endDate", "2026-12-22");

        List<Map<String, Object>> defs = service.missingFieldDefs(2L, 2L, values);

        assertEquals(2, defs.size());
        assertEquals("reason", defs.get(0).get("key"));
        assertEquals("请假理由", defs.get(0).get("label"));
        assertEquals("textarea", defs.get(0).get("type"));
        assertEquals("emergencyPhone", defs.get(1).get("key"));
        assertEquals("phonenum", defs.get(1).get("type"));
    }
}
