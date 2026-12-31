package com.cqust.campus.controller;

import com.cqust.campus.common.api.Result;
import com.cqust.campus.common.audit.AuditLog;
import com.cqust.campus.common.ratelimit.RateLimit;
import com.cqust.campus.common.util.SecurityUtils;
import com.cqust.campus.domain.dto.LoginRequest;
import com.cqust.campus.domain.vo.LoginResponse;
import com.cqust.campus.domain.vo.UserInfoVO;
import com.cqust.campus.security.LoginUser;
import com.cqust.campus.service.AuthService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 认证接口：登录 / 登出 / 当前用户 / 修改密码 / SSE ticket。
 */
@RestController
@RequestMapping("/api/v1/auth")
@Tag(name = "认证")
public class AuthController {

    private final AuthService authService;

    public AuthController(AuthService authService) {
        this.authService = authService;
    }

    @PostMapping("/login")
    @RateLimit(key = "login", limit = 10, windowSeconds = 60)
    @AuditLog(module = "认证", action = "登录")
    @Operation(summary = "登录（学号或工号）")
    public Result<LoginResponse> login(@Valid @RequestBody LoginRequest request) {
        return Result.ok(authService.login(request));
    }

    @PostMapping("/logout")
    @Operation(summary = "登出")
    public Result<Void> logout(@RequestHeader(value = "Authorization", required = false) String authorization) {
        if (authorization != null && authorization.startsWith("Bearer ")) {
            authService.logout(authorization.substring(7));
        }
        SecurityContextHolder.clearContext();
        return Result.ok();
    }

    @GetMapping("/me")
    @Operation(summary = "当前登录用户")
    public Result<UserInfoVO> me() {
        LoginUser user = SecurityUtils.currentUser();
        return Result.ok(UserInfoVO.from(user));
    }

    @PutMapping("/password")
    @RateLimit(key = "password", limit = 5, windowSeconds = 60)
    @AuditLog(module = "认证", action = "修改密码")
    @Operation(summary = "修改密码：校验原密码；新密码 8-32 位且含字母和数字；成功后吊销其他登录令牌")
    public Result<Map<String, Object>> changePassword(@RequestBody Map<String, String> payload) {
        LoginUser user = SecurityUtils.currentUser();
        int revoked = authService.changePassword(user, payload.get("oldPassword"), payload.get("newPassword"));
        return Result.ok(Map.of("revokedSessions", revoked));
    }

    @PostMapping("/sse-ticket")
    @Operation(summary = "签发 SSE 一次性 ticket（60 秒有效，仅用于 /chat/stream 查询参数认证）")
    public Result<Map<String, String>> sseTicket() {
        return Result.ok(Map.of("ticket", authService.issueSseTicket(SecurityUtils.currentUser())));
    }
}
