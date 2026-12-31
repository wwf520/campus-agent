package com.cqust.campus.ai.tools;

import com.cqust.campus.domain.entity.BizApplication;
import com.cqust.campus.domain.entity.BizCondition;
import com.cqust.campus.domain.entity.BizItem;
import com.cqust.campus.domain.entity.BizItemMaterial;
import com.cqust.campus.mapper.BizApplicationMapper;
import com.cqust.campus.mapper.BizConditionMapper;
import com.cqust.campus.mapper.BizItemMapper;
import com.cqust.campus.mapper.BizItemMaterialMapper;
import com.cqust.campus.service.ApplicationPrecheckService;
import com.cqust.campus.service.ConversationFormDraftService;
import com.cqust.campus.service.MaterialChecklistItem;
import com.cqust.campus.service.MaterialChecklistResult;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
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
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 7 工具单测：事项匹配、资格校验、材料完整性、表单草稿写入、提交只预检不写库、进度查询兜底话术。
 */
@ExtendWith(MockitoExtension.class)
class CampusToolsTest {

    @Mock
    private BizItemMapper itemMapper;
    @Mock
    private BizItemMaterialMapper materialMapper;
    @Mock
    private BizConditionMapper conditionMapper;
    @Mock
    private BizApplicationMapper applicationMapper;
    @Mock
    private ConversationFormDraftService draftService;
    @Mock
    private com.cqust.campus.service.MaterialChecklistService materialChecklistService;

    private final ObjectMapper objectMapper = new ObjectMapper();
    private CampusTools tools;

    @BeforeEach
    void setUp() {
        ApplicationPrecheckService precheck =
                new ApplicationPrecheckService(conditionMapper, materialChecklistService, objectMapper);
        tools = new CampusTools(itemMapper, materialMapper, applicationMapper, objectMapper,
                draftService, precheck);
    }

    @AfterEach
    void tearDown() {
        ToolContextHolder.clear();
    }

    private BizItem item() {
        BizItem item = new BizItem();
        item.setId(1L);
        item.setItemCode("NATIONAL_GRANT");
        item.setItemName("国家助学金申请");
        item.setMatchKeywords("助学金,国家助学金,资助申请");
        item.setStatus(1);
        item.setOnlineAvailable(1);
        item.setExpectedDays(15);
        return item;
    }

    private BizCondition condition(String type, String operator, String valueJson, String description) {
        BizCondition condition = new BizCondition();
        condition.setItemId(1L);
        condition.setConditionType(type);
        condition.setOperator(operator);
        condition.setValueJson(valueJson);
        condition.setDescription(description);
        return condition;
    }

    private Map<String, Object> draftView(List<String> missingFields) {
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("name", "李文锐");
        values.put("leaveType", "病假");
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("itemId", 1L);
        view.put("values", values);
        view.put("fieldCount", values.size());
        view.put("missingCount", missingFields.size());
        view.put("missingFields", missingFields);
        view.put("ready", missingFields.isEmpty());
        view.put("path", "/form?itemId=1&sessionId=9");
        view.put("formDraft", Map.of("sessionId", 9, "itemId", 1, "fieldCount", values.size()));
        return view;
    }

    @Test
    void matchProcessByKeyword() throws Exception {
        when(itemMapper.selectList(any())).thenReturn(List.of(item()));

        JsonNode result = objectMapper.readTree(tools.matchProcess("我想申请助学金"));

        assertTrue(result.path("success").asBoolean());
        assertEquals("NATIONAL_GRANT",
                result.path("data").path("items").get(0).path("itemCode").asText());
        assertEquals(1L, result.path("data").path("items").get(0).path("itemId").asLong());
    }

    @Test
    void eligibilityReportsMissingInformation() throws Exception {
        when(itemMapper.selectOne(any())).thenReturn(item());
        when(conditionMapper.selectList(any())).thenReturn(List.of(
                condition("difficultyLevel", "exists", "{}", "需完成家庭经济困难认定")));

        JsonNode result = objectMapper.readTree(tools.checkEligibility(
                "NATIONAL_GRANT", "2023级", "计算机学院", null, "在读"));

        assertFalse(result.path("success").asBoolean());
        assertEquals("INVALID_ARGS", result.path("code").asText());
        assertTrue(result.path("message").asText().contains("困难等级"));
    }

    @Test
    void eligibilityPassesWhenConditionsMet() throws Exception {
        when(itemMapper.selectOne(any())).thenReturn(item());
        when(conditionMapper.selectList(any())).thenReturn(List.of(
                condition("grade", "in", "{\"values\":[\"2021级\",\"2022级\",\"2023级\"]}", "面向 2021-2023 级"),
                condition("difficultyLevel", "exists", "{}", "需完成家庭经济困难认定")));

        JsonNode result = objectMapper.readTree(tools.checkEligibility(
                "NATIONAL_GRANT", "2023级", "计算机学院", "困难", "在读"));

        assertTrue(result.path("success").asBoolean());
        assertTrue(result.path("data").path("eligible").asBoolean());
    }

    @Test
    void validateMaterialsDetectsMissingRequiredItem() throws Exception {
        when(itemMapper.selectOne(any())).thenReturn(item());
        BizItemMaterial form = new BizItemMaterial();
        form.setMaterialName("国家助学金申请表");
        form.setRequired(1);
        BizItemMaterial idCard = new BizItemMaterial();
        idCard.setMaterialName("身份证复印件");
        idCard.setRequired(1);
        when(materialMapper.selectList(any())).thenReturn(List.of(form, idCard));

        JsonNode result = objectMapper.readTree(tools.validateMaterials(
                "NATIONAL_GRANT", "国家助学金申请表"));

        assertFalse(result.path("success").asBoolean());
        assertEquals("INVALID_ARGS", result.path("code").asText());
        assertTrue(result.path("message").asText().contains("身份证复印件"));
    }

    @Test
    void prefillFormWritesSessionDraftAndReturnsFormPath() throws Exception {
        ToolContextHolder.set(2L, 9L);
        when(itemMapper.selectOne(any())).thenReturn(item());
        Map<String, String> slots = new LinkedHashMap<>();
        slots.put("leaveType", "病假");
        when(draftService.splitDates(anyMap())).thenReturn(slots);
        when(draftService.fill(eq(2L), eq(9L), any(BizItem.class), anyMap(), any(), any()))
                .thenReturn(draftView(List.of("联系电话")));

        JsonNode result = objectMapper.readTree(tools.prefillForm(
                "NATIONAL_GRANT", null, null, null, null, "病假", null));

        assertTrue(result.path("success").asBoolean());
        assertEquals("/form?itemId=1&sessionId=9", result.path("data").path("path").asText());
        assertEquals(1, result.path("data").path("missingCount").asInt());
        assertTrue(result.path("message").asText().contains("申请表草稿"));
        verify(draftService).fill(eq(2L), eq(9L), any(BizItem.class), anyMap(),
                ArgumentMatchers.<String>isNull(), ArgumentMatchers.<List<String>>isNull());
    }

    @Test
    void submitApplicationOnlyPrechecksAndNeverWrites() throws Exception {
        ToolContextHolder.set(2L, 9L);
        when(itemMapper.selectOne(any())).thenReturn(item());
        when(applicationMapper.selectCount(any())).thenReturn(0L);
        when(draftService.get(9L, 1L)).thenReturn(null);
        when(draftService.fill(eq(2L), eq(9L), any(BizItem.class), anyMap(), any(), any()))
                .thenReturn(draftView(List.of()));
        when(draftService.values(anyMap())).thenReturn(new LinkedHashMap<>(Map.of("leaveType", "病假")));
        when(draftService.missingFields(anyMap())).thenReturn(List.of());
        when(draftService.providedMaterials(anyMap())).thenReturn(List.of());
        when(conditionMapper.selectList(any())).thenReturn(List.of());
        when(materialChecklistService.generate(anyLong(), anyLong(), any(), any()))
                .thenReturn(new MaterialChecklistResult(1L, "国家助学金申请", Map.of(),
                        List.of(new MaterialChecklistItem(1L, "国家助学金申请表", 1, null, false, true,
                                true, "AUTO_COLLECTED", "系统", null, false, false)), 1, 1, 0, 100));

        JsonNode result = objectMapper.readTree(tools.submitApplication("NATIONAL_GRANT", "摘要"));

        assertTrue(result.path("success").asBoolean());
        assertTrue(result.path("data").path("confirmRequired").asBoolean());
        assertEquals("/form?itemId=1&sessionId=9", result.path("data").path("path").asText());
        assertTrue(result.path("message").asText().contains("不会代为直接提交"));
        verify(applicationMapper, never()).insert(any(BizApplication.class));
    }

    @Test
    void submitApplicationRejectsWhenDraftHasMissingFields() throws Exception {
        ToolContextHolder.set(2L, 9L);
        when(itemMapper.selectOne(any())).thenReturn(item());
        when(applicationMapper.selectCount(any())).thenReturn(0L);
        when(draftService.get(9L, 1L)).thenReturn(null);
        when(draftService.fill(eq(2L), eq(9L), any(BizItem.class), anyMap(), any(), any()))
                .thenReturn(draftView(List.of("联系电话")));
        when(draftService.values(anyMap())).thenReturn(new LinkedHashMap<>());
        when(draftService.missingFields(anyMap())).thenReturn(List.of("联系电话"));

        JsonNode result = objectMapper.readTree(tools.submitApplication("NATIONAL_GRANT", null));

        assertFalse(result.path("success").asBoolean());
        assertEquals("INVALID_ARGS", result.path("code").asText());
        assertTrue(result.path("message").asText().contains("联系电话"));
        verify(applicationMapper, never()).insert(any(BizApplication.class));
    }

    @Test
    void progressReturnsReadableFallbackWhenNoApplication() throws Exception {
        ToolContextHolder.set(1L);
        when(applicationMapper.selectList(any())).thenReturn(List.of());

        JsonNode result = objectMapper.readTree(tools.queryProgress(""));

        assertFalse(result.path("success").asBoolean());
        assertEquals("NOT_FOUND", result.path("code").asText());
        assertTrue(result.path("message").asText().contains("还没有办件记录"));
    }

    @Test
    void validateMaterialsRejectsFragmentInsteadOfFullMaterialName() throws Exception {
        when(itemMapper.selectOne(any())).thenReturn(item());
        BizItemMaterial idCard = new BizItemMaterial();
        idCard.setMaterialName("身份证复印件");
        idCard.setRequired(1);
        when(materialMapper.selectList(any())).thenReturn(List.of(idCard));

        JsonNode fragment = objectMapper.readTree(tools.validateMaterials("NATIONAL_GRANT", "身份证"));
        assertFalse(fragment.path("success").asBoolean());
        assertTrue(fragment.path("message").asText().contains("身份证复印件"));

        JsonNode exact = objectMapper.readTree(tools.validateMaterials("NATIONAL_GRANT", "身份证复印件"));
        assertTrue(exact.path("success").asBoolean());
    }
}
