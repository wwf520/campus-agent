package com.cqust.campus.service;

import com.cqust.campus.common.api.ErrorCode;
import com.cqust.campus.common.exception.BusinessException;
import com.cqust.campus.domain.entity.BizCategory;
import com.cqust.campus.domain.entity.BizItem;
import com.cqust.campus.domain.entity.BizItemMaterial;
import com.cqust.campus.domain.entity.BizItemStep;
import com.cqust.campus.mapper.BizApplicationMapper;
import com.cqust.campus.mapper.BizCategoryMapper;
import com.cqust.campus.mapper.BizConditionMapper;
import com.cqust.campus.mapper.BizItemMapper;
import com.cqust.campus.mapper.BizItemMaterialMapper;
import com.cqust.campus.mapper.BizItemStepMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 流程配置单测：删除保护（分类有事项/事项有办件）与编码、步骤序号唯一校验。
 */
@ExtendWith(MockitoExtension.class)
class BizConfigServiceTest {

    @Mock
    private BizCategoryMapper categoryMapper;
    @Mock
    private BizItemMapper itemMapper;
    @Mock
    private BizItemStepMapper stepMapper;
    @Mock
    private BizItemMaterialMapper materialMapper;
    @Mock
    private BizConditionMapper conditionMapper;
    @Mock
    private BizApplicationMapper applicationMapper;
    @Mock
    private com.cqust.campus.mapper.SysOrgMapper orgMapper;
    @Mock
    private com.cqust.campus.mapper.SysRoleMapper roleMapper;
    @Mock
    private com.cqust.campus.mapper.SysUserMapper userMapper;

    private BizConfigService service;

    @BeforeEach
    void setUp() {
        service = new BizConfigService(categoryMapper, itemMapper, stepMapper,
                materialMapper, conditionMapper, applicationMapper, orgMapper, roleMapper, userMapper);
    }

    private BizCategory category(long id) {
        BizCategory category = new BizCategory();
        category.setId(id);
        category.setCategoryName("测试分类");
        return category;
    }

    private BizItem item(long id) {
        BizItem item = new BizItem();
        item.setId(id);
        item.setItemCode("P3_TEST");
        item.setItemName("测试事项");
        item.setCategoryId(1L);
        return item;
    }

    @Test
    void categoryDeleteBlockedWhenItemsExist() {
        when(categoryMapper.selectById(1L)).thenReturn(category(1L));
        when(itemMapper.selectCount(any())).thenReturn(2L);

        BusinessException error = assertThrows(BusinessException.class,
                () -> service.deleteCategory(1L));

        assertEquals(ErrorCode.PARAM_ERROR.getCode(), error.getCode());
        verify(categoryMapper, never()).deleteById(1L);
    }

    @Test
    void itemDeleteBlockedWhenApplicationsExist() {
        when(itemMapper.selectById(5L)).thenReturn(item(5L));
        when(applicationMapper.selectCount(any())).thenReturn(1L);

        BusinessException error = assertThrows(BusinessException.class,
                () -> service.deleteItem(5L));

        assertEquals(ErrorCode.PARAM_ERROR.getCode(), error.getCode());
        verify(itemMapper, never()).deleteById(5L);
    }

    @Test
    void createItemRejectsDuplicateCode() {
        when(categoryMapper.selectById(1L)).thenReturn(category(1L));
        when(itemMapper.selectCount(any())).thenReturn(1L);

        BusinessException error = assertThrows(BusinessException.class,
                () -> service.createItem(item(0L)));

        assertEquals(ErrorCode.PARAM_ERROR.getCode(), error.getCode());
    }

    @Test
    void createStepRejectsDuplicateStepNo() {
        when(itemMapper.selectById(5L)).thenReturn(item(5L));
        BizItemStep step = new BizItemStep();
        step.setStepNo(1);
        step.setStepName("提交");
        when(stepMapper.selectCount(any())).thenReturn(1L);

        BusinessException error = assertThrows(BusinessException.class,
                () -> service.createStep(5L, step));

        assertEquals(ErrorCode.PARAM_ERROR.getCode(), error.getCode());
    }

    @Test
    void createStepFillsDefaultsAndItemId() {
        when(itemMapper.selectById(5L)).thenReturn(item(5L));
        BizItemStep step = new BizItemStep();
        step.setStepNo(2);
        step.setStepName("审批");
        when(stepMapper.selectCount(any())).thenReturn(0L);
        when(stepMapper.insert(any(BizItemStep.class))).thenReturn(1);

        service.createStep(5L, step);

        ArgumentCaptor<BizItemStep> captor = ArgumentCaptor.forClass(BizItemStep.class);
        verify(stepMapper).insert(captor.capture());
        assertEquals(5L, captor.getValue().getItemId());
        assertEquals(1, captor.getValue().getHandleMode());
    }

    @Test
    void completenessFullConfigIsHundredPercent() {
        BizItem item = item(5L);
        item.setSummary("简介");
        item.setApplicableDesc("全日制在校生");
        item.setHandlerOrgId(1L);
        item.setExpectedDays(10);
        item.setMatchKeywords("助学金,补助");
        item.setFormSchema("[{\"key\":\"reason\"}]");
        when(itemMapper.selectById(5L)).thenReturn(item);
        BizItemStep step = new BizItemStep();
        step.setId(1L);
        step.setItemId(5L);
        step.setStepNo(1);
        when(stepMapper.selectList(any())).thenReturn(List.of(step));
        BizItemMaterial material = new BizItemMaterial();
        material.setId(1L);
        material.setItemId(5L);
        material.setRequired(1);
        when(materialMapper.selectList(any())).thenReturn(List.of(material));

        Map<String, Object> result = service.completeness(5L);

        assertEquals(100L, result.get("percent"));
        assertEquals(8L, result.get("okCount"));
        assertTrue(((List<?>) result.get("missing")).isEmpty());
    }

    @Test
    void completenessReportsMissingChecks() {
        when(itemMapper.selectById(5L)).thenReturn(item(5L));
        when(stepMapper.selectList(any())).thenReturn(List.of());
        when(materialMapper.selectList(any())).thenReturn(List.of());

        Map<String, Object> result = service.completeness(5L);

        assertEquals(0L, result.get("percent"));
        List<?> missing = (List<?>) result.get("missing");
        assertEquals(8, missing.size());
        assertTrue(missing.contains("办理步骤"));
        assertTrue(missing.contains("动态表单"));
    }

    @Test
    void createStepRejectsRoleHandlerWithoutRole() {
        when(itemMapper.selectById(5L)).thenReturn(item(5L));
        BizItemStep step = new BizItemStep();
        step.setStepNo(2);
        step.setStepName("角色审批");
        step.setHandlerType(ApproverResolver.HANDLER_ROLE);

        BusinessException error = assertThrows(BusinessException.class,
                () -> service.createStep(5L, step));

        assertEquals(ErrorCode.PARAM_ERROR.getCode(), error.getCode());
        assertTrue(error.getMessage().contains("处理角色"));
        verify(stepMapper, never()).insert(any(BizItemStep.class));
    }

    @Test
    void createStepRejectsUserHandlerWithoutUser() {
        when(itemMapper.selectById(5L)).thenReturn(item(5L));
        BizItemStep step = new BizItemStep();
        step.setStepNo(2);
        step.setStepName("成员审批");
        step.setHandlerType(ApproverResolver.HANDLER_USER);

        BusinessException error = assertThrows(BusinessException.class,
                () -> service.createStep(5L, step));

        assertEquals(ErrorCode.PARAM_ERROR.getCode(), error.getCode());
        assertTrue(error.getMessage().contains("处理成员"));
    }

    @Test
    void createStepRejectsOrgHandlerWithoutOrg() {
        when(itemMapper.selectById(5L)).thenReturn(item(5L));
        BizItemStep step = new BizItemStep();
        step.setStepNo(2);
        step.setStepName("部门审批");
        step.setHandlerType(ApproverResolver.HANDLER_ORG);

        BusinessException error = assertThrows(BusinessException.class,
                () -> service.createStep(5L, step));

        assertEquals(ErrorCode.PARAM_ERROR.getCode(), error.getCode());
        assertTrue(error.getMessage().contains("承办部门"));
    }

    @Test
    void createStepNormalizesInitiatorNode() {
        when(itemMapper.selectById(5L)).thenReturn(item(5L));
        BizItemStep step = new BizItemStep();
        step.setStepNo(1);
        step.setStepName("学生提交申请");
        step.setStepType(ApproverResolver.STEP_START);
        step.setHandlerType(ApproverResolver.HANDLER_USER);
        step.setHandlerUserId(7L);
        when(stepMapper.selectCount(any())).thenReturn(0L);
        when(stepMapper.insert(any(BizItemStep.class))).thenReturn(1);

        service.createStep(5L, step);

        ArgumentCaptor<BizItemStep> captor = ArgumentCaptor.forClass(BizItemStep.class);
        verify(stepMapper).insert(captor.capture());
        assertEquals(ApproverResolver.STEP_START, captor.getValue().getStepType());
        assertEquals(ApproverResolver.HANDLER_SYSTEM, captor.getValue().getHandlerType());
        assertEquals(null, captor.getValue().getHandlerUserId());
    }

    @Test
    void createStepValidatesRoleAndUserAndOrg() {
        when(itemMapper.selectById(5L)).thenReturn(item(5L));
        when(stepMapper.selectCount(any())).thenReturn(0L);
        when(stepMapper.insert(any(BizItemStep.class))).thenReturn(1);
        com.cqust.campus.domain.entity.SysRole role = new com.cqust.campus.domain.entity.SysRole();
        role.setId(9L);
        role.setStatus(1);
        when(roleMapper.selectById(9L)).thenReturn(role);
        BizItemStep roleStep = new BizItemStep();
        roleStep.setStepNo(2);
        roleStep.setStepName("角色审批");
        roleStep.setHandlerType(ApproverResolver.HANDLER_ROLE);
        roleStep.setHandlerRoleId(9L);
        service.createStep(5L, roleStep);

        com.cqust.campus.domain.entity.SysOrg org = new com.cqust.campus.domain.entity.SysOrg();
        org.setId(1L);
        org.setStatus(1);
        when(orgMapper.selectById(1L)).thenReturn(org);
        BizItemStep orgStep = new BizItemStep();
        orgStep.setStepNo(3);
        orgStep.setStepName("部门审批");
        orgStep.setHandlerType(ApproverResolver.HANDLER_ORG);
        orgStep.setHandlerOrgId(1L);
        service.createStep(5L, orgStep);

        com.cqust.campus.domain.entity.SysUser member = new com.cqust.campus.domain.entity.SysUser();
        member.setId(7L);
        member.setStatus(1);
        when(userMapper.selectById(7L)).thenReturn(member);
        BizItemStep userStep = new BizItemStep();
        userStep.setStepNo(4);
        userStep.setStepName("成员审批");
        userStep.setHandlerType(ApproverResolver.HANDLER_USER);
        userStep.setHandlerUserId(7L);
        service.createStep(5L, userStep);
    }

    @Test
    void updateStepRejectsDuplicateStepNo() {
        BizItemStep existing = new BizItemStep();
        existing.setId(1L);
        existing.setItemId(5L);
        existing.setStepNo(2);
        when(stepMapper.selectById(1L)).thenReturn(existing);
        when(stepMapper.selectCount(any())).thenReturn(1L);
        BizItemStep update = new BizItemStep();
        update.setStepNo(3);
        update.setStepName("学院初审");
        update.setHandlerType(ApproverResolver.HANDLER_COUNSELOR);

        BusinessException error = assertThrows(BusinessException.class,
                () -> service.updateStep(1L, update));

        assertEquals(ErrorCode.PARAM_ERROR.getCode(), error.getCode());
        assertTrue(error.getMessage().contains("序号已存在"));
        verify(stepMapper, never()).updateById(any(BizItemStep.class));
    }

    @Test
    void deleteStepBlockedWhenActiveApplicationAtStep() {
        BizItemStep existing = new BizItemStep();
        existing.setId(1L);
        existing.setItemId(5L);
        existing.setStepNo(2);
        when(stepMapper.selectById(1L)).thenReturn(existing);
        when(applicationMapper.selectCount(any())).thenReturn(1L);

        BusinessException error = assertThrows(BusinessException.class,
                () -> service.deleteStep(1L));

        assertEquals(ErrorCode.PARAM_ERROR.getCode(), error.getCode());
        assertTrue(error.getMessage().contains("进行中"));
        verify(stepMapper, never()).deleteById(1L);
    }

    @Test
    void updateStepNoBlockedWhenActiveApplicationAtStep() {
        BizItemStep existing = new BizItemStep();
        existing.setId(1L);
        existing.setItemId(5L);
        existing.setStepNo(2);
        when(stepMapper.selectById(1L)).thenReturn(existing);
        when(stepMapper.selectCount(any())).thenReturn(0L);
        when(applicationMapper.selectCount(any())).thenReturn(1L);
        BizItemStep update = new BizItemStep();
        update.setStepNo(3);
        update.setStepName("学院初审");
        update.setHandlerType(ApproverResolver.HANDLER_COUNSELOR);

        BusinessException error = assertThrows(BusinessException.class,
                () -> service.updateStep(1L, update));

        assertEquals(ErrorCode.PARAM_ERROR.getCode(), error.getCode());
        assertTrue(error.getMessage().contains("禁止修改步骤序号"));
        verify(stepMapper, never()).updateById(any(BizItemStep.class));
    }
}
