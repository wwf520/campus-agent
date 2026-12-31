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
 * 提交前双预检测试：资格条件（年级归一、未认定、起止时间推导）与必需材料完整性。
 */
@ExtendWith(MockitoExtension.class)
class ApplicationPrecheckServiceTest {

    @Mock
    private BizConditionMapper conditionMapper;
    @Mock
    private MaterialChecklistService materialChecklistService;

    private ApplicationPrecheckService service;

    @BeforeEach
    void setUp() {
        service = new ApplicationPrecheckService(conditionMapper, materialChecklistService, new ObjectMapper());
    }

    private BizItem item(long id, String code, String name) {
        BizItem item = new BizItem();
        item.setId(id);
        item.setItemCode(code);
        item.setItemName(name);
        item.setStatus(1);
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
    void eligibilityPassesWithNormalizedGrade() {
        when(conditionMapper.selectList(any())).thenReturn(List.of(
                condition("grade", "in", "{\"values\":[\"2021级\",\"2022级\",\"2023级\",\"2024级\"]}",
                        "面向 2021-2024 级全日制在校生"),
                condition("difficultyLevel", "exists", "{}", "需完成本学年家庭经济困难认定")));

        ApplicationPrecheckService.EligibilityResult result = service.checkEligibility(
                item(1L, "NATIONAL_GRANT", "国家助学金申请"),
                Map.of("grade", "2023", "difficultyLevel", "特别困难"));

        assertTrue(result.eligible());
        assertTrue(result.missing().isEmpty());
    }

    @Test
    void eligibilityTreatsUnrecognizedDifficultyAsMissing() {
        when(conditionMapper.selectList(any())).thenReturn(List.of(
                condition("grade", "in", "{\"values\":[\"2023级\"]}", "面向 2023 级"),
                condition("difficultyLevel", "exists", "{}", "需完成本学年家庭经济困难认定")));

        ApplicationPrecheckService.EligibilityResult result = service.checkEligibility(
                item(1L, "NATIONAL_GRANT", "国家助学金申请"),
                Map.of("grade", "2023", "difficultyLevel", "未认定"));

        assertFalse(result.eligible());
        assertTrue(result.missing().contains("困难等级"));
        assertTrue(result.message().contains("资格校验缺少必要信息"));
    }

    @Test
    void eligibilityRejectsGradeOutOfRange() {
        when(conditionMapper.selectList(any())).thenReturn(List.of(
                condition("grade", "in", "{\"values\":[\"2021级\",\"2022级\",\"2023级\",\"2024级\"]}",
                        "面向 2021-2024 级全日制在校生")));

        ApplicationPrecheckService.EligibilityResult result = service.checkEligibility(
                item(1L, "NATIONAL_GRANT", "国家助学金申请"),
                Map.of("grade", "2019", "difficultyLevel", "困难"));

        assertFalse(result.eligible());
        assertTrue(result.failed().contains("面向 2021-2024 级全日制在校生"));
        assertTrue(result.message().contains("暂不满足办理条件"));
    }

    @Test
    void eligibilityDerivesTimeRangeFromStructuredDates() {
        when(conditionMapper.selectList(any())).thenReturn(List.of(
                condition("leaveType", "exists", "{}", "需明确请假类型"),
                condition("timeRange", "exists", "{}", "需明确起止时间")));

        ApplicationPrecheckService.EligibilityResult result = service.checkEligibility(
                item(2L, "LEAVE_APPLY", "学生请假办理"),
                Map.of("leaveType", "病假", "startDate", "2026-12-20", "endDate", "2026-12-22"));

        assertTrue(result.eligible());
    }

    @Test
    void eligibilityReportsMissingLeaveType() {
        when(conditionMapper.selectList(any())).thenReturn(List.of(
                condition("leaveType", "exists", "{}", "需明确请假类型"),
                condition("timeRange", "exists", "{}", "需明确起止时间")));

        ApplicationPrecheckService.EligibilityResult result = service.checkEligibility(
                item(2L, "LEAVE_APPLY", "学生请假办理"),
                Map.of("startDate", "2026-12-20", "endDate", "2026-12-22"));

        assertFalse(result.eligible());
        assertTrue(result.missing().contains("请假类型"));
        assertFalse(result.missing().contains("起止时间"));
    }

    private MaterialChecklistResult checklist() {
        return new MaterialChecklistResult(1L, "国家助学金申请", Map.of(), List.of(
                new MaterialChecklistItem(1L, "国家助学金申请表", 1, null, false, true,
                        false, "TODO", null, null, true, false),
                new MaterialChecklistItem(2L, "家庭经济困难认定表", 1, null, true, true,
                        true, "AUTO_COLLECTED", "学工系统", null, false, false),
                new MaterialChecklistItem(3L, "家长知情书", 1, null, false, false,
                        false, "TODO", null, null, true, false)), 2, 1, 1, 50);
    }

    @Test
    void materialsCompleteWhenAutoCollectedOrDeclared() {
        when(materialChecklistService.generate(2L, 1L, "特别困难", "在读")).thenReturn(checklist());

        ApplicationPrecheckService.MaterialResult result = service.checkMaterials(2L,
                item(1L, "NATIONAL_GRANT", "国家助学金申请"),
                Map.of("difficultyLevel", "特别困难", "enrollmentStatus", "在读"),
                List.of("国家助学金申请表"));

        assertTrue(result.complete());
        assertTrue(result.missing().isEmpty());
        assertTrue(result.required().contains("家庭经济困难认定表"));
    }

    @Test
    void materialsReportMissingWhenNotDeclared() {
        when(materialChecklistService.generate(2L, 1L, null, null)).thenReturn(checklist());

        ApplicationPrecheckService.MaterialResult result = service.checkMaterials(2L,
                item(1L, "NATIONAL_GRANT", "国家助学金申请"), Map.of(), null);

        assertFalse(result.complete());
        assertTrue(result.missing().contains("国家助学金申请表"));
        assertFalse(result.missing().contains("家庭经济困难认定表"));
        assertFalse(result.missing().contains("家长知情书"));
        assertTrue(result.message().contains("材料不完整"));
    }

    @Test
    void requiredUploadMaterialNeedsUploadedAttachment() {
        MaterialChecklistResult withUpload = new MaterialChecklistResult(1L, "国家助学金申请", Map.of(), List.of(
                new MaterialChecklistItem(1L, "国家助学金申请表", 1, null, false, true,
                        false, "TODO", null, null, true, false),
                new MaterialChecklistItem(4L, "家庭经济困难佐证材料", 1, null, false, true,
                        false, "TODO", null, null, false, true),
                new MaterialChecklistItem(5L, "选交的补充说明", 1, null, false, false,
                        false, "TODO", null, null, false, true)), 2, 0, 2, 0);
        when(materialChecklistService.generate(2L, 1L, null, null)).thenReturn(withUpload);

        ApplicationPrecheckService.MaterialResult missing = service.checkMaterials(2L,
                item(1L, "NATIONAL_GRANT", "国家助学金申请"),
                Map.of(), List.of("国家助学金申请表"));
        assertFalse(missing.complete());
        assertTrue(missing.missing().contains("家庭经济困难佐证材料"));
        assertFalse(missing.missing().contains("选交的补充说明"));
        assertTrue(missing.message().contains("需上传附件"));
        assertTrue(missing.message().contains("家庭经济困难佐证材料"));

        ApplicationPrecheckService.MaterialResult uploaded = service.checkMaterials(2L,
                item(1L, "NATIONAL_GRANT", "国家助学金申请"),
                Map.of(), List.of("国家助学金申请表"), java.util.Set.of(4L));
        assertTrue(uploaded.complete());
        assertTrue(uploaded.missing().isEmpty());
    }
}
