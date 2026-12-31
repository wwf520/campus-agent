package com.cqust.campus.controller;

import com.cqust.campus.common.api.Result;
import com.cqust.campus.common.audit.AuditLog;
import com.cqust.campus.service.AdminRbacService;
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

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 用户与权限管理（P4-05 / D 阶段）：用户管理、角色与菜单 CRUD、角色菜单分配。
 */
@RestController
@RequestMapping("/api/v1/admin")
@PreAuthorize("hasAuthority('system:user')")
@Tag(name = "管理端")
public class AdminRbacController {

    private final AdminRbacService rbacService;

    public AdminRbacController(AdminRbacService rbacService) {
        this.rbacService = rbacService;
    }

    @GetMapping("/users")
    @Operation(summary = "用户分页（学号/工号/姓名/角色筛选，含学籍扩展字段）")
    public Result<Map<String, Object>> users(@RequestParam(required = false) String keyword,
                                             @RequestParam(required = false) Long roleId,
                                             @RequestParam(defaultValue = "1") long page,
                                             @RequestParam(defaultValue = "10") long size) {
        return Result.ok(rbacService.pageUsers(keyword, roleId, page, size));
    }

    @PostMapping("/users")
    @AuditLog(module = "用户权限", action = "新建账号")
    @Operation(summary = "新建账号（学号/工号至少其一，默认初始密码 Campus@2026，角色必选）")
    public Result<Map<String, Object>> createUser(@RequestBody Map<String, Object> payload) {
        return Result.ok(rbacService.createUser(payload));
    }

    @PutMapping("/users/{id}")
    @AuditLog(module = "用户权限", action = "编辑用户")
    @Operation(summary = "编辑用户与学籍扩展字段（姓名/联系方式/专业/年级/班级/入学年份/学籍状态/困难等级/状态）")
    public Result<Void> updateUser(@PathVariable Long id, @RequestBody Map<String, String> payload) {
        rbacService.updateUser(id, payload);
        return Result.ok(null);
    }

    @PutMapping("/users/{id}/roles")
    @AuditLog(module = "用户权限", action = "分配角色")
    @Operation(summary = "分配用户角色（assignments:[{roleId,orgId}] 支持多角色与组织范围；兼容 roleIds 整组替换，保存即生效）")
    public Result<Void> assignRoles(@PathVariable Long id, @RequestBody Map<String, Object> payload) {
        Object rawAssignments = payload == null ? null : payload.get("assignments");
        if (rawAssignments instanceof List<?> list) {
            List<Map<String, Object>> assignments = new ArrayList<>();
            for (Object element : list) {
                if (element instanceof Map<?, ?> map) {
                    Map<String, Object> assignment = new LinkedHashMap<>();
                    assignment.put("roleId", map.get("roleId"));
                    assignment.put("orgId", map.get("orgId"));
                    assignments.add(assignment);
                }
            }
            rbacService.assignUserRolesScoped(id, assignments);
        } else {
            Object rawRoleIds = payload == null ? null : payload.get("roleIds");
            List<Long> roleIds = new ArrayList<>();
            if (rawRoleIds instanceof List<?> list) {
                for (Object element : list) {
                    if (element instanceof Number number) {
                        roleIds.add(number.longValue());
                    } else if (element != null && !String.valueOf(element).isBlank()) {
                        roleIds.add(Long.valueOf(String.valueOf(element).trim()));
                    }
                }
            }
            rbacService.assignUserRoles(id, roleIds);
        }
        return Result.ok(null);
    }

    @GetMapping("/users/staff")
    @Operation(summary = "辅导员候选（STAFF 角色用户）")
    public Result<List<Map<String, Object>>> staffs() {
        return Result.ok(rbacService.staffs());
    }

    @GetMapping("/roles")
    @Operation(summary = "角色列表")
    public Result<List<Map<String, Object>>> roles() {
        return Result.ok(rbacService.roles());
    }

    @PostMapping("/roles")
    @AuditLog(module = "用户权限", action = "新增角色")
    @Operation(summary = "新增角色（编码唯一，2-32 位大写字母/数字/下划线）")
    public Result<Map<String, Object>> createRole(@RequestBody Map<String, Object> payload) {
        return Result.ok(rbacService.createRole(payload));
    }

    @PutMapping("/roles/{id}")
    @AuditLog(module = "用户权限", action = "编辑角色")
    @Operation(summary = "编辑角色（内置角色编码不可改，ADMIN 不可停用）")
    public Result<Map<String, Object>> updateRole(@PathVariable Long id, @RequestBody Map<String, Object> payload) {
        return Result.ok(rbacService.updateRole(id, payload));
    }

    @DeleteMapping("/roles/{id}")
    @AuditLog(module = "用户权限", action = "删除角色")
    @Operation(summary = "删除角色（内置角色/已分配用户/被流程节点引用时禁止）")
    public Result<Boolean> deleteRole(@PathVariable Long id) {
        rbacService.deleteRole(id);
        return Result.ok(true);
    }

    @GetMapping("/menus")
    @Operation(summary = "菜单树（含停用/隐藏项与操作权限标识，供分配与维护）")
    public Result<List<Map<String, Object>>> menuTree() {
        return Result.ok(rbacService.menuTree());
    }

    @PostMapping("/menus")
    @AuditLog(module = "用户权限", action = "新增菜单")
    @Operation(summary = "新增菜单（路由与权限标识唯一）")
    public Result<Map<String, Object>> createMenu(@RequestBody Map<String, Object> payload) {
        return Result.ok(rbacService.createMenu(payload));
    }

    @PutMapping("/menus/{id}")
    @AuditLog(module = "用户权限", action = "编辑菜单")
    @Operation(summary = "编辑菜单（防环，“用户与权限”菜单受保护）")
    public Result<Map<String, Object>> updateMenu(@PathVariable Long id, @RequestBody Map<String, Object> payload) {
        return Result.ok(rbacService.updateMenu(id, payload));
    }

    @DeleteMapping("/menus/{id}")
    @AuditLog(module = "用户权限", action = "删除菜单")
    @Operation(summary = "删除菜单（受保护菜单/有下级/已分配给角色时禁止）")
    public Result<Boolean> deleteMenu(@PathVariable Long id) {
        rbacService.deleteMenu(id);
        return Result.ok(true);
    }

    @GetMapping("/roles/{id}/menus")
    @Operation(summary = "角色已分配菜单ID")
    public Result<List<Long>> roleMenus(@PathVariable Long id) {
        return Result.ok(rbacService.roleMenuIds(id));
    }

    @PutMapping("/roles/{id}/menus")
    @AuditLog(module = "用户权限", action = "分配菜单")
    @Operation(summary = "分配角色菜单（整组替换，用户下次拉取菜单即生效）")
    public Result<Void> assignMenus(@PathVariable Long id, @RequestBody Map<String, List<Long>> payload) {
        rbacService.assignRoleMenus(id, payload.get("menuIds"));
        return Result.ok(null);
    }
}
