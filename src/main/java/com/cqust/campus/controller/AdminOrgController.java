package com.cqust.campus.controller;

import com.cqust.campus.common.api.Result;
import com.cqust.campus.common.audit.AuditLog;
import com.cqust.campus.domain.entity.SysOrg;
import com.cqust.campus.service.AdminOrgService;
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
 * 组织管理接口（C6）：学院/职能部门 CRUD，供用户归属与流程节点处理人下拉使用。
 */
@RestController
@RequestMapping("/api/v1/admin/orgs")
@PreAuthorize("hasAuthority('system:user')")
@Tag(name = "管理端")
public class AdminOrgController {

    private final AdminOrgService orgService;

    public AdminOrgController(AdminOrgService orgService) {
        this.orgService = orgService;
    }

    @GetMapping
    @Operation(summary = "组织列表（学院/职能部门，含层级）")
    public Result<List<SysOrg>> list() {
        return Result.ok(orgService.list());
    }

    @PostMapping
    @AuditLog(module = "组织管理", action = "新增组织")
    @Operation(summary = "新增组织")
    public Result<SysOrg> create(@RequestBody SysOrg org) {
        return Result.ok(orgService.create(org));
    }

    @PutMapping("/{id}")
    @AuditLog(module = "组织管理", action = "修改组织")
    @Operation(summary = "修改组织")
    public Result<SysOrg> update(@PathVariable Long id, @RequestBody SysOrg org) {
        return Result.ok(orgService.update(id, org));
    }

    @DeleteMapping("/{id}")
    @AuditLog(module = "组织管理", action = "删除组织")
    @Operation(summary = "删除组织（有下级/用户/节点/角色范围引用时禁止）")
    public Result<Boolean> delete(@PathVariable Long id) {
        orgService.delete(id);
        return Result.ok(true);
    }
}
