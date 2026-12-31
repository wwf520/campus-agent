package com.cqust.campus.controller;

import com.cqust.campus.common.api.Result;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 系统探活接口：用于冒烟测试与部署检查。
 */
@RestController
@RequestMapping("/api/v1/system")
@Tag(name = "系统")
public class SystemController {

    @GetMapping("/ping")
    @Operation(summary = "认证探活（任意登录角色）")
    public Result<String> ping() {
        return Result.ok("pong");
    }

    @GetMapping("/admin/ping")
    @PreAuthorize("hasAuthority('system:user')")
    @Operation(summary = "管理员探活（仅 ADMIN）")
    public Result<String> adminPing() {
        return Result.ok("admin-pong");
    }
}
