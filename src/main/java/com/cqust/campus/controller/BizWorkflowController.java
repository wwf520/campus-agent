package com.cqust.campus.controller;

import com.cqust.campus.common.api.Result;
import com.cqust.campus.common.audit.AuditLog;
import com.cqust.campus.common.util.SecurityUtils;
import com.cqust.campus.security.LoginUser;
import com.cqust.campus.service.ApplicationWorkflowService;
import com.cqust.campus.service.WorkflowActionResult;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 审批流转（P3-08）：同意/驳回（当前节点审批人），撤回/重提（申请人）。
 */
@RestController
@RequestMapping("/api/v1/biz/applications")
@Tag(name = "办件链路")
public class BizWorkflowController {

    private final ApplicationWorkflowService applicationWorkflowService;

    public BizWorkflowController(ApplicationWorkflowService applicationWorkflowService) {
        this.applicationWorkflowService = applicationWorkflowService;
    }

    @GetMapping("/{id}")
    @Operation(summary = "办件详情：当前状态、节点、审批记录与可执行动作")
    public Result<Map<String, Object>> detail(@PathVariable Long id) {
        LoginUser user = SecurityUtils.currentUser();
        boolean admin = user.getRoles() != null && user.getRoles().contains("ADMIN");
        return Result.ok(applicationWorkflowService.detail(user.getId(), admin, id));
    }

    @PostMapping("/{id}/approve")
    @PreAuthorize("hasAuthority('application:approve')")
    @AuditLog(module = "办件审批", action = "同意")
    @Operation(summary = "同意：推进到下一节点；末节点通过后状态为已通过")
    public Result<WorkflowActionResult> approve(@PathVariable Long id,
                                                @RequestParam(required = false) String remark) {
        LoginUser user = SecurityUtils.currentUser();
        boolean admin = user.getRoles() != null && user.getRoles().contains("ADMIN");
        return Result.ok(applicationWorkflowService.approve(user.getId(), admin, id, remark));
    }

    @PostMapping("/{id}/reject")
    @PreAuthorize("hasAuthority('application:approve')")
    @AuditLog(module = "办件审批", action = "驳回")
    @Operation(summary = "驳回：必须填写原因，状态置为已驳回")
    public Result<WorkflowActionResult> reject(@PathVariable Long id,
                                               @RequestParam String remark) {
        LoginUser user = SecurityUtils.currentUser();
        boolean admin = user.getRoles() != null && user.getRoles().contains("ADMIN");
        return Result.ok(applicationWorkflowService.reject(user.getId(), admin, id, remark));
    }

    @PostMapping("/{id}/materials/{materialId}/confirm")
    @PreAuthorize("hasAuthority('application:approve')")
    @AuditLog(module = "办件审批", action = "确认纸质材料")
    @Operation(summary = "确认线下纸质材料：辅导员/审批人标记学生是否已提交对应纸质材料（status：1 已提交 / 2 未提交）")
    public Result<Map<String, Object>> confirmMaterial(@PathVariable Long id,
                                                       @PathVariable Long materialId,
                                                       @RequestParam int status,
                                                       @RequestParam(required = false) String remark) {
        LoginUser user = SecurityUtils.currentUser();
        boolean admin = user.getRoles() != null && user.getRoles().contains("ADMIN");
        return Result.ok(applicationWorkflowService.confirmMaterial(
                user.getId(), admin, id, materialId, status, remark));
    }

    @PostMapping("/{id}/withdraw")
    @AuditLog(module = "办件审批", action = "撤回")
    @Operation(summary = "撤回：申请人撤回已提交/审核中的办件")
    public Result<WorkflowActionResult> withdraw(@PathVariable Long id) {
        return Result.ok(applicationWorkflowService.withdraw(
                SecurityUtils.currentUser().getId(), id));
    }

    @PostMapping("/{id}/resubmit")
    @AuditLog(module = "办件审批", action = "重提")
    @Operation(summary = "重提：被驳回后重新提交，节点与截止日期重置")
    public Result<WorkflowActionResult> resubmit(@PathVariable Long id) {
        return Result.ok(applicationWorkflowService.resubmit(
                SecurityUtils.currentUser().getId(), id));
    }
}
