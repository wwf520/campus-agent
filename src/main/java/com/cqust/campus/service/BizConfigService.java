package com.cqust.campus.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.cqust.campus.common.api.ErrorCode;
import com.cqust.campus.common.exception.BusinessException;
import com.cqust.campus.domain.entity.BizApplication;
import com.cqust.campus.domain.entity.BizCategory;
import com.cqust.campus.domain.entity.BizCondition;
import com.cqust.campus.domain.entity.BizItem;
import com.cqust.campus.domain.entity.BizItemMaterial;
import com.cqust.campus.domain.entity.BizItemStep;
import com.cqust.campus.domain.entity.SysOrg;
import com.cqust.campus.domain.entity.SysRole;
import com.cqust.campus.domain.entity.SysUser;
import com.cqust.campus.mapper.BizApplicationMapper;
import com.cqust.campus.mapper.BizCategoryMapper;
import com.cqust.campus.mapper.BizConditionMapper;
import com.cqust.campus.mapper.BizItemMapper;
import com.cqust.campus.mapper.BizItemMaterialMapper;
import com.cqust.campus.mapper.BizItemStepMapper;
import com.cqust.campus.mapper.SysOrgMapper;
import com.cqust.campus.mapper.SysRoleMapper;
import com.cqust.campus.mapper.SysUserMapper;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 流程配置（P3-01）：分类/事项/步骤/材料/条件五组配置 CRUD，含删除保护。
 */
@Service
public class BizConfigService {

    private final BizCategoryMapper categoryMapper;
    private final BizItemMapper itemMapper;
    private final BizItemStepMapper stepMapper;
    private final BizItemMaterialMapper materialMapper;
    private final BizConditionMapper conditionMapper;
    private final BizApplicationMapper applicationMapper;
    private final SysOrgMapper orgMapper;
    private final SysRoleMapper roleMapper;
    private final SysUserMapper userMapper;

    public BizConfigService(BizCategoryMapper categoryMapper,
                            BizItemMapper itemMapper,
                            BizItemStepMapper stepMapper,
                            BizItemMaterialMapper materialMapper,
                            BizConditionMapper conditionMapper,
                            BizApplicationMapper applicationMapper,
                            SysOrgMapper orgMapper,
                            SysRoleMapper roleMapper,
                            SysUserMapper userMapper) {
        this.categoryMapper = categoryMapper;
        this.itemMapper = itemMapper;
        this.stepMapper = stepMapper;
        this.materialMapper = materialMapper;
        this.conditionMapper = conditionMapper;
        this.applicationMapper = applicationMapper;
        this.orgMapper = orgMapper;
        this.roleMapper = roleMapper;
        this.userMapper = userMapper;
    }

    public List<BizCategory> listCategories() {
        return categoryMapper.selectList(new QueryWrapper<BizCategory>().orderByAsc("sort_no"));
    }

    public BizCategory createCategory(BizCategory category) {
        if (category.getCategoryName() == null || category.getCategoryName().isBlank()) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "分类名称不能为空");
        }
        Long exists = categoryMapper.selectCount(new QueryWrapper<BizCategory>()
                .eq("category_name", category.getCategoryName().trim()));
        if (exists != null && exists > 0) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "分类名称已存在");
        }
        category.setId(null);
        category.setCategoryName(category.getCategoryName().trim());
        if (category.getStatus() == null) {
            category.setStatus(1);
        }
        if (category.getSortNo() == null) {
            category.setSortNo(0);
        }
        categoryMapper.insert(category);
        return category;
    }

    public BizCategory updateCategory(long id, BizCategory category) {
        requireCategory(id);
        category.setId(id);
        categoryMapper.updateById(category);
        return category;
    }

    public void deleteCategory(long id) {
        requireCategory(id);
        Long items = itemMapper.selectCount(new QueryWrapper<BizItem>().eq("category_id", id));
        if (items != null && items > 0) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "该分类下仍有事项，请先移出或删除事项");
        }
        categoryMapper.deleteById(id);
    }

    public Page<BizItem> pageItems(long current, long size, String keyword, Long categoryId,
                                   Integer status, String academicYear) {
        Page<BizItem> page = new Page<>(Math.max(current, 1), Math.min(Math.max(size, 1), 50));
        QueryWrapper<BizItem> query = new QueryWrapper<>();
        if (keyword != null && !keyword.isBlank()) {
            String trimmed = keyword.trim();
            query.and(wrapper -> wrapper.like("item_name", trimmed)
                    .or().like("item_code", trimmed)
                    .or().like("match_keywords", trimmed));
        }
        if (categoryId != null) {
            query.eq("category_id", categoryId);
        }
        if (status != null) {
            query.eq("status", status);
        }
        if (academicYear != null && !academicYear.isBlank()) {
            query.eq("academic_year", academicYear.trim());
        }
        query.orderByAsc("category_id").orderByAsc("sort_no").orderByDesc("id");
        return itemMapper.selectPage(page, query);
    }

    public Map<String, Object> itemDetail(long id) {
        BizItem item = requireItem(id);
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("item", item);
        detail.put("steps", listSteps(id));
        detail.put("materials", listMaterials(id));
        detail.put("conditions", listConditions(id));
        return detail;
    }

    public BizItem createItem(BizItem item) {
        if (item.getItemCode() == null || item.getItemCode().isBlank()) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "事项编码不能为空");
        }
        if (item.getItemName() == null || item.getItemName().isBlank()) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "事项名称不能为空");
        }
        if (item.getCategoryId() == null) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "请选择所属分类");
        }
        requireCategory(item.getCategoryId());
        Long exists = itemMapper.selectCount(new QueryWrapper<BizItem>()
                .eq("item_code", item.getItemCode().trim()));
        if (exists != null && exists > 0) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "事项编码已存在");
        }
        item.setId(null);
        item.setItemCode(item.getItemCode().trim());
        if (item.getStatus() == null) {
            item.setStatus(1);
        }
        if (item.getOnlineAvailable() == null) {
            item.setOnlineAvailable(1);
        }
        if (item.getSortNo() == null) {
            item.setSortNo(0);
        }
        if (item.getAcademicYear() == null || item.getAcademicYear().isBlank()) {
            item.setAcademicYear("2025-2026");
        }
        if (item.getVersion() == null) {
            item.setVersion(1);
        }
        itemMapper.insert(item);
        return item;
    }

    /**
     * 配置完整度（P4-02）：8 项检查——简介/适用对象/承办部门/预计天数/步骤/必需材料/匹配关键词/动态表单。
     */
    public Map<String, Object> completeness(long itemId) {
        BizItem item = requireItem(itemId);
        List<BizItemStep> steps = listSteps(itemId);
        List<BizItemMaterial> materials = listMaterials(itemId);

        List<Map<String, Object>> checks = new ArrayList<>();
        addCheck(checks, "summary", "一句话说明",
                filled(item.getSummary()), "补充事项简介，大厅卡片与详情页会展示");
        addCheck(checks, "applicableDesc", "适用对象说明",
                filled(item.getApplicableDesc()), "说明面向哪些学生，便于匹配与展示");
        addCheck(checks, "handlerOrg", "承办部门",
                item.getHandlerOrgId() != null, "指定主办部门，审批与指引会引用");
        addCheck(checks, "expectedDays", "预计办结天数",
                item.getExpectedDays() != null && item.getExpectedDays() > 0,
                "用于计算预计办结日期与临期提醒");
        addCheck(checks, "steps", "办理步骤",
                !steps.isEmpty(), "至少配置 1 个审批/办理节点");
        addCheck(checks, "materials", "必需材料",
                materials.stream().anyMatch(material -> material.getRequired() != null
                        && material.getRequired() == 1),
                "至少配置 1 项必需材料，材料清单据此生成");
        addCheck(checks, "matchKeywords", "匹配关键词",
                filled(item.getMatchKeywords()), "供智能咨询规则初筛匹配该事项");
        addCheck(checks, "formSchema", "动态表单",
                filled(item.getFormSchema()), "配置表单字段，填报页按此渲染");

        long okCount = checks.stream().filter(check -> Boolean.TRUE.equals(check.get("ok"))).count();
        List<String> missing = checks.stream()
                .filter(check -> !Boolean.TRUE.equals(check.get("ok")))
                .map(check -> String.valueOf(check.get("label")))
                .toList();
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("itemId", item.getId());
        view.put("itemName", item.getItemName());
        view.put("percent", Math.round(okCount * 100.0 / checks.size()));
        view.put("okCount", okCount);
        view.put("total", checks.size());
        view.put("checks", checks);
        view.put("missing", missing);
        return view;
    }

    private void addCheck(List<Map<String, Object>> checks, String key, String label,
                          boolean ok, String hint) {
        Map<String, Object> check = new LinkedHashMap<>();
        check.put("key", key);
        check.put("label", label);
        check.put("ok", ok);
        check.put("hint", hint);
        checks.add(check);
    }

    private boolean filled(String value) {
        return value != null && !value.isBlank();
    }

    public BizItem updateItem(long id, BizItem item) {
        requireItem(id);
        item.setId(id);
        itemMapper.updateById(item);
        return item;
    }

    public void deleteItem(long id) {
        requireItem(id);
        Long applications = applicationMapper.selectCount(
                new QueryWrapper<BizApplication>().eq("item_id", id));
        if (applications != null && applications > 0) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "该事项已有办件记录，不能删除，可将状态改为停用");
        }
        itemMapper.deleteById(id);
    }

    public List<BizItemStep> listSteps(long itemId) {
        return stepMapper.selectList(new QueryWrapper<BizItemStep>()
                .eq("item_id", itemId)
                .orderByAsc("step_no"));
    }

    public BizItemStep createStep(long itemId, BizItemStep step) {
        requireItem(itemId);
        validateAndNormalizeStep(step);
        Long exists = stepMapper.selectCount(new QueryWrapper<BizItemStep>()
                .eq("item_id", itemId)
                .eq("step_no", step.getStepNo()));
        if (exists != null && exists > 0) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "该步骤序号已存在");
        }
        step.setId(null);
        step.setItemId(itemId);
        stepMapper.insert(step);
        return step;
    }

    public BizItemStep updateStep(long stepId, BizItemStep step) {
        BizItemStep existing = stepMapper.selectById(stepId);
        if (existing == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "步骤不存在");
        }
        validateAndNormalizeStep(step);
        if (!step.getStepNo().equals(existing.getStepNo())) {
            Long dup = stepMapper.selectCount(new QueryWrapper<BizItemStep>()
                    .eq("item_id", existing.getItemId())
                    .eq("step_no", step.getStepNo())
                    .ne("id", stepId));
            if (dup != null && dup > 0) {
                throw new BusinessException(ErrorCode.PARAM_ERROR, "该步骤序号已存在");
            }
            if (hasActiveApplicationsAtStep(existing.getItemId(), existing.getStepNo())) {
                throw new BusinessException(ErrorCode.PARAM_ERROR, "该步骤有进行中的办件停留在当前节点，禁止修改步骤序号");
            }
        }
        step.setId(stepId);
        step.setItemId(existing.getItemId());
        stepMapper.updateById(step);
        return step;
    }

    public void deleteStep(long stepId) {
        BizItemStep existing = stepMapper.selectById(stepId);
        if (existing == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "步骤不存在");
        }
        if (hasActiveApplicationsAtStep(existing.getItemId(), existing.getStepNo())) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "该步骤有进行中的办件停留在当前节点，禁止删除");
        }
        stepMapper.deleteById(stepId);
    }

    private boolean hasActiveApplicationsAtStep(Long itemId, Integer stepNo) {
        if (itemId == null || stepNo == null) {
            return false;
        }
        Long count = applicationMapper.selectCount(new QueryWrapper<BizApplication>()
                .eq("item_id", itemId)
                .in("status", List.of(1, 2))
                .eq("current_step_no", stepNo));
        return count != null && count > 0;
    }

    /**
     * 节点配置校验与归一化（B2）：发起/系统节点不带处理人；审批节点按处理人类型校验部门/角色/成员存在且启用。
     */
    private void validateAndNormalizeStep(BizItemStep step) {
        if (step.getStepName() == null || step.getStepName().isBlank()) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "步骤名称不能为空");
        }
        if (step.getStepNo() == null) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "步骤序号不能为空");
        }
        int stepType = step.getStepType() == null ? ApproverResolver.STEP_APPROVE : step.getStepType();
        if (stepType != ApproverResolver.STEP_START && stepType != ApproverResolver.STEP_APPROVE
                && stepType != ApproverResolver.STEP_SYSTEM) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "节点类型不合法");
        }
        step.setStepType(stepType);
        if (step.getHandleMode() == null) {
            step.setHandleMode(1);
        }
        if (stepType != ApproverResolver.STEP_APPROVE) {
            step.setHandlerType(ApproverResolver.HANDLER_SYSTEM);
            step.setHandlerOrgId(null);
            step.setHandlerRoleId(null);
            step.setHandlerUserId(null);
            return;
        }
        int handlerType = step.getHandlerType() == null
                ? (step.getHandlerOrgId() != null ? ApproverResolver.HANDLER_ORG : ApproverResolver.HANDLER_COUNSELOR)
                : step.getHandlerType();
        if (handlerType < ApproverResolver.HANDLER_ORG || handlerType > ApproverResolver.HANDLER_SYSTEM) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "处理人类型不合法");
        }
        step.setHandlerType(handlerType);
        switch (handlerType) {
            case ApproverResolver.HANDLER_ORG -> {
                requireOrg(step.getHandlerOrgId());
                step.setHandlerRoleId(null);
                step.setHandlerUserId(null);
            }
            case ApproverResolver.HANDLER_ROLE -> {
                if (step.getHandlerRoleId() == null) {
                    throw new BusinessException(ErrorCode.PARAM_ERROR, "角色处理节点必须选择处理角色");
                }
                SysRole role = roleMapper.selectById(step.getHandlerRoleId());
                if (role == null || role.getStatus() == null || role.getStatus() != 1) {
                    throw new BusinessException(ErrorCode.PARAM_ERROR, "处理角色不存在或已停用");
                }
                if (step.getHandlerOrgId() != null) {
                    requireOrg(step.getHandlerOrgId());
                }
                step.setHandlerUserId(null);
            }
            case ApproverResolver.HANDLER_USER -> {
                if (step.getHandlerUserId() == null) {
                    throw new BusinessException(ErrorCode.PARAM_ERROR, "成员处理节点必须选择处理成员");
                }
                SysUser user = userMapper.selectById(step.getHandlerUserId());
                if (user == null || user.getStatus() == null || user.getStatus() != 1) {
                    throw new BusinessException(ErrorCode.PARAM_ERROR, "处理成员不存在或已停用");
                }
                step.setHandlerOrgId(null);
                step.setHandlerRoleId(null);
            }
            default -> {
                step.setHandlerOrgId(null);
                step.setHandlerRoleId(null);
                step.setHandlerUserId(null);
            }
        }
    }

    private void requireOrg(Long orgId) {
        if (orgId == null) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "部门处理节点必须选择承办部门");
        }
        SysOrg org = orgMapper.selectById(orgId);
        if (org == null || org.getStatus() == null || org.getStatus() != 1) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "承办部门不存在或已停用");
        }
    }

    public List<BizItemMaterial> listMaterials(long itemId) {
        return materialMapper.selectList(new QueryWrapper<BizItemMaterial>()
                .eq("item_id", itemId)
                .orderByAsc("sort_no"));
    }

    public BizItemMaterial createMaterial(long itemId, BizItemMaterial material) {
        requireItem(itemId);
        if (material.getMaterialName() == null || material.getMaterialName().isBlank()) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "材料名称不能为空");
        }
        material.setId(null);
        material.setItemId(itemId);
        if (material.getCopies() == null) {
            material.setCopies(1);
        }
        if (material.getRequired() == null) {
            material.setRequired(1);
        }
        if (material.getNeedSeal() == null) {
            material.setNeedSeal(0);
        }
        if (material.getNeedUpload() == null) {
            material.setNeedUpload(0);
        }
        if (material.getSortNo() == null) {
            material.setSortNo(0);
        }
        materialMapper.insert(material);
        return material;
    }

    public BizItemMaterial updateMaterial(long materialId, BizItemMaterial material) {
        BizItemMaterial existing = materialMapper.selectById(materialId);
        if (existing == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "材料不存在");
        }
        material.setId(materialId);
        material.setItemId(existing.getItemId());
        materialMapper.updateById(material);
        return material;
    }

    public void deleteMaterial(long materialId) {
        if (materialMapper.selectById(materialId) == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "材料不存在");
        }
        materialMapper.deleteById(materialId);
    }

    public List<BizCondition> listConditions(long itemId) {
        return conditionMapper.selectList(new QueryWrapper<BizCondition>()
                .eq("item_id", itemId)
                .orderByAsc("id"));
    }

    public BizCondition createCondition(long itemId, BizCondition condition) {
        requireItem(itemId);
        if (condition.getConditionType() == null || condition.getConditionType().isBlank()) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "条件类型不能为空");
        }
        if (condition.getValueJson() == null || condition.getValueJson().isBlank()) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "条件取值不能为空");
        }
        condition.setId(null);
        condition.setItemId(itemId);
        if (condition.getOperator() == null || condition.getOperator().isBlank()) {
            condition.setOperator("eq");
        }
        conditionMapper.insert(condition);
        return condition;
    }

    public BizCondition updateCondition(long conditionId, BizCondition condition) {
        BizCondition existing = conditionMapper.selectById(conditionId);
        if (existing == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "条件不存在");
        }
        condition.setId(conditionId);
        condition.setItemId(existing.getItemId());
        conditionMapper.updateById(condition);
        return condition;
    }

    public void deleteCondition(long conditionId) {
        if (conditionMapper.selectById(conditionId) == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "条件不存在");
        }
        conditionMapper.deleteById(conditionId);
    }

    private BizCategory requireCategory(long id) {
        BizCategory category = categoryMapper.selectById(id);
        if (category == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "分类不存在：" + id);
        }
        return category;
    }

    private BizItem requireItem(long id) {
        BizItem item = itemMapper.selectById(id);
        if (item == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "事项不存在：" + id);
        }
        return item;
    }
}
