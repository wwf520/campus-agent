package com.cqust.campus.controller;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.cqust.campus.common.api.Result;
import com.cqust.campus.common.audit.AuditLog;
import com.cqust.campus.domain.entity.BizCondition;
import com.cqust.campus.domain.entity.BizItem;
import com.cqust.campus.domain.entity.BizItemMaterial;
import com.cqust.campus.domain.entity.BizItemStep;
import com.cqust.campus.service.BizConfigService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 事项/步骤/材料/条件配置（P3-01 第 2~5 组）。
 */
@RestController
@RequestMapping("/api/v1/biz")
@Tag(name = "流程配置")
public class BizItemConfigController {

    private final BizConfigService bizConfigService;

    public BizItemConfigController(BizConfigService bizConfigService) {
        this.bizConfigService = bizConfigService;
    }

    @GetMapping("/items")
    @Operation(summary = "事项分页（关键词/分类/状态/学年）")
    public Result<Page<BizItem>> pageItems(@RequestParam(defaultValue = "1") long page,
                                           @RequestParam(defaultValue = "10") long size,
                                           @RequestParam(required = false) String keyword,
                                           @RequestParam(required = false) Long categoryId,
                                           @RequestParam(required = false) Integer status,
                                           @RequestParam(required = false) String academicYear) {
        return Result.ok(bizConfigService.pageItems(page, size, keyword, categoryId, status, academicYear));
    }

    @GetMapping("/items/{id}/completeness")
    @PreAuthorize("hasAuthority('process:manage')")
    @Operation(summary = "事项配置完整度（8 项检查与缺失提示）")
    public Result<Map<String, Object>> completeness(@PathVariable Long id) {
        return Result.ok(bizConfigService.completeness(id));
    }

    @GetMapping("/items/{id}")
    @Operation(summary = "事项详情（含步骤/材料/条件）")
    public Result<Map<String, Object>> itemDetail(@PathVariable Long id) {
        return Result.ok(bizConfigService.itemDetail(id));
    }

    @PostMapping("/items")
    @PreAuthorize("hasAuthority('process:manage')")
    @AuditLog(module = "流程配置", action = "新增事项")
    @Operation(summary = "新增事项")
    public Result<BizItem> createItem(@RequestBody BizItem item) {
        return Result.ok(bizConfigService.createItem(item));
    }

    @PutMapping("/items/{id}")
    @PreAuthorize("hasAuthority('process:manage')")
    @AuditLog(module = "流程配置", action = "修改事项")
    @Operation(summary = "修改事项")
    public Result<BizItem> updateItem(@PathVariable Long id, @RequestBody BizItem item) {
        return Result.ok(bizConfigService.updateItem(id, item));
    }

    @DeleteMapping("/items/{id}")
    @PreAuthorize("hasAuthority('process:manage')")
    @AuditLog(module = "流程配置", action = "删除事项")
    @Operation(summary = "删除事项（已有办件时禁止，可停用）")
    public Result<Boolean> deleteItem(@PathVariable Long id) {
        bizConfigService.deleteItem(id);
        return Result.ok(true);
    }

    @GetMapping("/items/{id}/steps")
    @Operation(summary = "事项步骤列表")
    public Result<List<BizItemStep>> listSteps(@PathVariable Long id) {
        return Result.ok(bizConfigService.listSteps(id));
    }

    @PostMapping("/items/{id}/steps")
    @PreAuthorize("hasAuthority('process:manage')")
    @AuditLog(module = "流程配置", action = "新增步骤")
    @Operation(summary = "新增步骤")
    public Result<BizItemStep> createStep(@PathVariable Long id, @RequestBody BizItemStep step) {
        return Result.ok(bizConfigService.createStep(id, step));
    }

    @PutMapping("/items/steps/{stepId}")
    @PreAuthorize("hasAuthority('process:manage')")
    @AuditLog(module = "流程配置", action = "修改步骤")
    @Operation(summary = "修改步骤")
    public Result<BizItemStep> updateStep(@PathVariable Long stepId, @RequestBody BizItemStep step) {
        return Result.ok(bizConfigService.updateStep(stepId, step));
    }

    @DeleteMapping("/items/steps/{stepId}")
    @PreAuthorize("hasAuthority('process:manage')")
    @AuditLog(module = "流程配置", action = "删除步骤")
    @Operation(summary = "删除步骤")
    public Result<Boolean> deleteStep(@PathVariable Long stepId) {
        bizConfigService.deleteStep(stepId);
        return Result.ok(true);
    }

    @GetMapping("/items/{id}/materials")
    @Operation(summary = "事项材料列表")
    public Result<List<BizItemMaterial>> listMaterials(@PathVariable Long id) {
        return Result.ok(bizConfigService.listMaterials(id));
    }

    @PostMapping("/items/{id}/materials")
    @PreAuthorize("hasAuthority('process:manage')")
    @AuditLog(module = "流程配置", action = "新增材料")
    @Operation(summary = "新增材料要求")
    public Result<BizItemMaterial> createMaterial(@PathVariable Long id, @RequestBody BizItemMaterial material) {
        return Result.ok(bizConfigService.createMaterial(id, material));
    }

    @PutMapping("/items/materials/{materialId}")
    @PreAuthorize("hasAuthority('process:manage')")
    @AuditLog(module = "流程配置", action = "修改材料")
    @Operation(summary = "修改材料要求")
    public Result<BizItemMaterial> updateMaterial(@PathVariable Long materialId,
                                                  @RequestBody BizItemMaterial material) {
        return Result.ok(bizConfigService.updateMaterial(materialId, material));
    }

    @DeleteMapping("/items/materials/{materialId}")
    @PreAuthorize("hasAuthority('process:manage')")
    @AuditLog(module = "流程配置", action = "删除材料")
    @Operation(summary = "删除材料要求")
    public Result<Boolean> deleteMaterial(@PathVariable Long materialId) {
        bizConfigService.deleteMaterial(materialId);
        return Result.ok(true);
    }

    @GetMapping("/items/{id}/conditions")
    @Operation(summary = "事项适用条件列表")
    public Result<List<BizCondition>> listConditions(@PathVariable Long id) {
        return Result.ok(bizConfigService.listConditions(id));
    }

    @PostMapping("/items/{id}/conditions")
    @PreAuthorize("hasAuthority('process:manage')")
    @AuditLog(module = "流程配置", action = "新增条件")
    @Operation(summary = "新增适用条件")
    public Result<BizCondition> createCondition(@PathVariable Long id, @RequestBody BizCondition condition) {
        return Result.ok(bizConfigService.createCondition(id, condition));
    }

    @PutMapping("/items/conditions/{conditionId}")
    @PreAuthorize("hasAuthority('process:manage')")
    @AuditLog(module = "流程配置", action = "修改条件")
    @Operation(summary = "修改适用条件")
    public Result<BizCondition> updateCondition(@PathVariable Long conditionId,
                                                @RequestBody BizCondition condition) {
        return Result.ok(bizConfigService.updateCondition(conditionId, condition));
    }

    @DeleteMapping("/items/conditions/{conditionId}")
    @PreAuthorize("hasAuthority('process:manage')")
    @AuditLog(module = "流程配置", action = "删除条件")
    @Operation(summary = "删除适用条件")
    public Result<Boolean> deleteCondition(@PathVariable Long conditionId) {
        bizConfigService.deleteCondition(conditionId);
        return Result.ok(true);
    }
}
