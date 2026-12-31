package com.cqust.campus.controller;

import com.cqust.campus.common.api.Result;
import com.cqust.campus.common.audit.AuditLog;
import com.cqust.campus.domain.entity.BizCategory;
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
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 事项分类配置（P3-01 第 1 组）。
 */
@RestController
@RequestMapping("/api/v1/biz/categories")
@Tag(name = "流程配置")
public class BizCategoryController {

    private final BizConfigService bizConfigService;

    public BizCategoryController(BizConfigService bizConfigService) {
        this.bizConfigService = bizConfigService;
    }

    @GetMapping
    @Operation(summary = "分类列表（按排序号）")
    public Result<List<BizCategory>> list() {
        return Result.ok(bizConfigService.listCategories());
    }

    @PostMapping
    @PreAuthorize("hasAuthority('process:manage')")
    @AuditLog(module = "流程配置", action = "新增分类")
    @Operation(summary = "新增分类")
    public Result<BizCategory> create(@RequestBody BizCategory category) {
        return Result.ok(bizConfigService.createCategory(category));
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('process:manage')")
    @AuditLog(module = "流程配置", action = "修改分类")
    @Operation(summary = "修改分类")
    public Result<BizCategory> update(@PathVariable Long id, @RequestBody BizCategory category) {
        return Result.ok(bizConfigService.updateCategory(id, category));
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasAuthority('process:manage')")
    @AuditLog(module = "流程配置", action = "删除分类")
    @Operation(summary = "删除分类（存在事项时禁止）")
    public Result<Boolean> delete(@PathVariable Long id) {
        bizConfigService.deleteCategory(id);
        return Result.ok(true);
    }
}
