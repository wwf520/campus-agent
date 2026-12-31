package com.cqust.campus.controller;

import com.cqust.campus.common.api.Result;
import com.cqust.campus.common.audit.AuditLog;
import com.cqust.campus.common.util.SecurityUtils;
import com.cqust.campus.service.ApplicationProgressService;
import com.cqust.campus.service.ApplicationReminderService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 进度查询与节点提醒（P3-09）：我的办件、动态时间线、站内信。
 */
@RestController
@RequestMapping("/api/v1/biz")
@Tag(name = "办件链路")
public class BizProgressController {

    private final ApplicationProgressService progressService;
    private final ApplicationReminderService reminderService;

    public BizProgressController(ApplicationProgressService progressService,
                                 ApplicationReminderService reminderService) {
        this.progressService = progressService;
        this.reminderService = reminderService;
    }

    @GetMapping("/applications")
    @Operation(summary = "我的办件：状态筛选、关键词搜索、学院/专业/年级/班级筛选、节点进度")
    public Result<Map<String, Object>> myApplications(
            @RequestParam(required = false) Integer status,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) Long college,
            @RequestParam(required = false) String major,
            @RequestParam(required = false) String grade,
            @RequestParam(required = false) String className,
            @RequestParam(defaultValue = "1") long page,
            @RequestParam(defaultValue = "10") long size) {
        return Result.ok(progressService.pageMy(SecurityUtils.currentUser().getId(),
                status, keyword, college, major, grade, className, page, size));
    }

    @GetMapping("/applications/filter-options")
    @PreAuthorize("hasAuthority('application:approve')")
    @Operation(summary = "办件筛选选项：学院/专业/年级/班级")
    public Result<Map<String, Object>> filterOptions() {
        return Result.ok(progressService.filterOptions());
    }

    @GetMapping("/applications/pending")
    @PreAuthorize("hasAuthority('application:approve')")
    @Operation(summary = "待我审批（ADMIN 全部进行中；其他用户按节点处理人配置匹配；支持姓名模糊搜索与学院/专业/年级/班级筛选）")
    public Result<Map<String, Object>> pending(@RequestParam(required = false) String keyword,
                                               @RequestParam(required = false) Long college,
                                               @RequestParam(required = false) String major,
                                               @RequestParam(required = false) String grade,
                                               @RequestParam(required = false) String className,
                                               @RequestParam(defaultValue = "1") long page,
                                               @RequestParam(defaultValue = "10") long size) {
        var user = SecurityUtils.currentUser();
        boolean admin = user.getRoles() != null && user.getRoles().contains("ADMIN");
        return Result.ok(progressService.pagePending(user.getId(), admin, keyword, college, major, grade, className, page, size));
    }

    @GetMapping("/applications/handled")
    @PreAuthorize("hasAuthority('application:approve')")
    @Operation(summary = "我已审批：按本人审批动作筛选，支持关键词与学院/专业/年级/班级筛选")
    public Result<Map<String, Object>> handled(@RequestParam(required = false) Integer action,
                                               @RequestParam(required = false) String keyword,
                                               @RequestParam(required = false) Long college,
                                               @RequestParam(required = false) String major,
                                               @RequestParam(required = false) String grade,
                                               @RequestParam(required = false) String className,
                                               @RequestParam(defaultValue = "1") long page,
                                               @RequestParam(defaultValue = "10") long size) {
        return Result.ok(progressService.pageHandled(SecurityUtils.currentUser().getId(),
                action, keyword, college, major, grade, className, page, size));
    }

    @DeleteMapping("/applications/{id}")
    @AuditLog(module = "办件链路", action = "删除已取消办件")
    @Operation(summary = "删除已取消的办件（仅申请人，记录与提醒级联清理）")
    public Result<Void> deleteApplication(@PathVariable Long id) {
        progressService.deleteCanceled(SecurityUtils.currentUser().getId(), id);
        return Result.ok(null);
    }

    @GetMapping("/applications/{id}/timeline")
    @Operation(summary = "动态时间线：提交、审批记录、当前节点与预计办结")
    public Result<Map<String, Object>> timeline(@PathVariable Long id) {
        var user = SecurityUtils.currentUser();
        boolean admin = user.getRoles() != null && user.getRoles().contains("ADMIN");
        return Result.ok(progressService.timeline(user.getId(), admin, id));
    }

    @GetMapping("/reminders")
    @Operation(summary = "我的提醒列表（可按办件过滤、只看未读）")
    public Result<List<Map<String, Object>>> reminders(
            @RequestParam(required = false) Long applicationId,
            @RequestParam(defaultValue = "false") boolean unreadOnly) {
        return Result.ok(reminderService.listByUser(
                SecurityUtils.currentUser().getId(), applicationId, unreadOnly));
    }

    @GetMapping("/reminders/unread-count")
    @Operation(summary = "未读提醒数量")
    public Result<Map<String, Object>> unreadCount() {
        return Result.ok(Map.of("unread", reminderService.unreadCount(
                SecurityUtils.currentUser().getId())));
    }

    @PostMapping("/reminders/{id}/read")
    @Operation(summary = "标记提醒已读")
    public Result<Void> markRead(@PathVariable Long id) {
        reminderService.markRead(SecurityUtils.currentUser().getId(), id);
        return Result.ok(null);
    }

    @PostMapping("/reminders/scan")
    @PreAuthorize("hasAuthority('process:manage')")
    @AuditLog(module = "办件提醒", action = "手动扫描派发")
    @Operation(summary = "手动触发临期扫描与提醒派发（管理员，演示用）")
    public Result<Map<String, Object>> scan() {
        return Result.ok(reminderService.triggerScan());
    }
}
