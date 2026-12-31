package com.cqust.campus.controller;

import com.cqust.campus.common.api.Result;
import com.cqust.campus.common.audit.AuditLog;
import com.cqust.campus.common.util.SecurityUtils;
import com.cqust.campus.service.UnmatchedQuestionService;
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
 * 未命中问题分析（P4-03）：聚合列表、处理动作与统计。
 */
@RestController
@RequestMapping("/api/v1/admin/unmatched")
@PreAuthorize("hasAuthority('unmatched:manage')")
@Tag(name = "管理端")
public class UnmatchedController {

    private final UnmatchedQuestionService unmatchedService;

    public UnmatchedController(UnmatchedQuestionService unmatchedService) {
        this.unmatchedService = unmatchedService;
    }

    @GetMapping("/questions")
    @Operation(summary = "未命中问题分页（状态/关键词），按频次倒序")
    public Result<Map<String, Object>> page(@RequestParam(required = false) Integer status,
                                            @RequestParam(required = false) String keyword,
                                            @RequestParam(defaultValue = "1") long page,
                                            @RequestParam(defaultValue = "10") long size) {
        return Result.ok(unmatchedService.page(status, keyword, page, size));
    }

    @PostMapping("/questions/{id}/handle")
    @AuditLog(module = "未命中分析", action = "处理问题")
    @Operation(summary = "处理问题：1 已处理（可注明补充了什么） / 2 已忽略")
    public Result<Void> handle(@PathVariable Long id,
                               @RequestParam int status,
                               @RequestParam(required = false) String note) {
        unmatchedService.handle(SecurityUtils.currentUser().getId(), id, status, note);
        return Result.ok(null);
    }

    @PostMapping("/questions/{id}/reopen")
    @AuditLog(module = "未命中分析", action = "重新打开")
    @Operation(summary = "重新打开为待处理")
    public Result<Void> reopen(@PathVariable Long id) {
        unmatchedService.reopen(id);
        return Result.ok(null);
    }

    @GetMapping("/summary")
    @Operation(summary = "未命中统计：待处理/已处理/已忽略与累计次数")
    public Result<Map<String, Object>> summary() {
        return Result.ok(unmatchedService.summary());
    }
}
