package com.cqust.campus.service;

import com.cqust.campus.domain.entity.BizCondition;
import com.cqust.campus.domain.entity.BizItem;
import com.cqust.campus.mapper.BizConditionMapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/**
 * E2/E3 修复测试：数值/中文标签比较与材料名称匹配。
 */
@ExtendWith(MockitoExtension.class)
class ApplicationPrecheckFixTest {

    @Mock
    private BizConditionMapper conditionMapper;
    @Mock
    private MaterialChecklistService materialChecklistService;

    private ApplicationPrecheckService service;

    @BeforeEach
    void setUp() {
        service = new ApplicationPrecheckService(conditionMapper, materialChecklistService, new ObjectMapper());
    }

    private BizItem item(long id) {
        BizItem item = new BizItem();
        item.setId(id);
        item.setItemName("测试事项");
        return item;
    }

    private BizCondition condition(String type, String operator, String valueJson, String description) {
        BizCondition condition = new BizCondition();
        condition.setConditionType(type);
        condition.setOperator(operator);
        condition.setValueJson(valueJson);
        condition.setDescription(description);
        return condition;
    }

    @Test
    void difficultyGteComparesChineseLabelsNumerically() {
        when(conditionMapper.selectList(any())).thenReturn(List.of(
                condition("difficultyLevel", "gte", "{\"value\":\"困难\"}", "困难及以上可申请")));

        ApplicationPrecheckService.EligibilityResult eligible = service.checkEligibility(
                item(1L), Map.of("difficultyLevel", "特别困难"));
        assertTrue(eligible.eligible());

        ApplicationPrecheckService.EligibilityResult rejected = service.checkEligibility(
                item(1L), Map.of("difficultyLevel", "一般困难"));
        assertFalse(rejected.eligible());
        assertTrue(rejected.failed().contains("困难及以上可申请"));
    }

    @Test
    void gradeLteComparesYearsNumericallyNotByString() {
        when(conditionMapper.selectList(any())).thenReturn(List.of(
                condition("grade", "lte", "{\"value\":\"2023级\"}", "2023 级及以前可申请")));

        // 字符串比较 "2022" > "2023级" 会误判，数值比较 2022 <= 2023 应通过
        assertTrue(service.checkEligibility(item(1L), Map.of("grade", "2022")).eligible());
        assertFalse(service.checkEligibility(item(1L), Map.of("grade", "2024")).eligible());
    }

    @Test
    void declaredMaterialMustMatchFullName() {
        MaterialChecklistItem idCard = new MaterialChecklistItem(1L, "身份证复印件", 1, "自行准备",
                false, true, false, "TODO", null, null, false, false);
        when(materialChecklistService.generate(2L, 5L, null, null)).thenReturn(
                new MaterialChecklistResult(5L, "测试事项", Map.of(), List.of(idCard), 1, 0, 1, 0));

        // 只提供“身份证”不再视为“身份证复印件”已备
        ApplicationPrecheckService.MaterialResult fragment = service.checkMaterials(2L, item(5L),
                Map.of(), List.of("身份证"));
        assertFalse(fragment.complete());
        assertTrue(fragment.missing().contains("身份证复印件"));

        // 精确名称或包含完整材料名可通过
        assertTrue(service.checkMaterials(2L, item(5L), Map.of(), List.of("身份证复印件")).complete());
        assertTrue(service.checkMaterials(2L, item(5L), Map.of(), List.of("身份证复印件（已备）")).complete());
    }
}
