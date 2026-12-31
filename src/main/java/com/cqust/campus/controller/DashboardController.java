package com.cqust.campus.controller;

import com.cqust.campus.common.api.Result;
import com.cqust.campus.service.DashboardService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 数据驾驶舱（P4-01）：四指标 + 趋势 + 分布。
 */
@RestController
@RequestMapping("/api/v1/admin")
@Tag(name = "管理端")
public class DashboardController {

    private final DashboardService dashboardService;

    public DashboardController(DashboardService dashboardService) {
        this.dashboardService = dashboardService;
    }

    @GetMapping("/dashboard")
    @PreAuthorize("hasAuthority('dashboard:view')")
    @Operation(summary = "驾驶舱统计：咨询量/办理量/检索命中率/平均办理时限与图表数据")
    public Result<Map<String, Object>> overview() {
        return Result.ok(dashboardService.overview());
    }
}
