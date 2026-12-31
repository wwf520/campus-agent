package com.cqust.campus.controller;

import com.cqust.campus.common.api.Result;
import com.cqust.campus.service.AdminLogService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 日志与效果评测（P4-04）：问答日志、用户评价与检索评测批次。
 */
@RestController
@RequestMapping("/api/v1/admin/logs")
@PreAuthorize("hasAuthority('eval:view')")
@Tag(name = "管理端")
public class AdminLogController {

    private final AdminLogService adminLogService;

    public AdminLogController(AdminLogService adminLogService) {
        this.adminLogService = adminLogService;
    }

    @GetMapping("/qa")
    @Operation(summary = "问答日志分页（回答状态/意图/关键词筛选）")
    public Result<Map<String, Object>> qaPage(@RequestParam(required = false) Integer answerStatus,
                                              @RequestParam(required = false) String intent,
                                              @RequestParam(required = false) String keyword,
                                              @RequestParam(defaultValue = "1") long page,
                                              @RequestParam(defaultValue = "10") long size) {
        return Result.ok(adminLogService.qaPage(answerStatus, intent, keyword, page, size));
    }

    @GetMapping("/qa/{id}")
    @Operation(summary = "问答日志详情：Top 召回、引用条款、回答片段与用户评价")
    public Result<Map<String, Object>> qaDetail(@PathVariable Long id) {
        return Result.ok(adminLogService.qaDetail(id));
    }

    @GetMapping("/feedback")
    @Operation(summary = "用户评价分页（好评/差评筛选）")
    public Result<Map<String, Object>> feedbackPage(@RequestParam(required = false) Integer rating,
                                                    @RequestParam(defaultValue = "1") long page,
                                                    @RequestParam(defaultValue = "10") long size) {
        return Result.ok(adminLogService.feedbackPage(rating, page, size));
    }

    @GetMapping("/eval/batches")
    @Operation(summary = "检索评测批次：各方案命中率与平均耗时")
    public Result<List<Map<String, Object>>> evalBatches() {
        return Result.ok(adminLogService.evalBatches());
    }
}
