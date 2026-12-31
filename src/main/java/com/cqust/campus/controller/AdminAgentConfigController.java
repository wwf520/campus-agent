package com.cqust.campus.controller;

import com.cqust.campus.common.api.Result;
import com.cqust.campus.common.audit.AuditLog;
import com.cqust.campus.common.util.SecurityUtils;
import com.cqust.campus.security.LoginUser;
import com.cqust.campus.service.AgentConfigService;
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

import java.util.Map;

/**
 * 管理端「Agent 配置」：模型服务与 API Key、检索与拒答策略、提示词，保存后即时生效。
 */
@RestController
@RequestMapping("/api/v1/admin/agent-config")
@PreAuthorize("hasAuthority('agent:config')")
@Tag(name = "Agent 配置")
public class AdminAgentConfigController {

    private final AgentConfigService agentConfigService;

    public AdminAgentConfigController(AgentConfigService agentConfigService) {
        this.agentConfigService = agentConfigService;
    }

    @GetMapping
    @Operation(summary = "Agent 配置总览（API Key 仅返回掩码与来源，不返回明文）")
    public Result<Map<String, Object>> config() {
        return Result.ok(agentConfigService.view());
    }

    @PutMapping
    @AuditLog(module = "Agent配置", action = "修改模型与策略配置")
    @Operation(summary = "保存模型服务、API Key、拒答阈值与检索参数（仅提交的字段生效，留空的 API Key 保持不变，clearApiKey=true 回退环境变量）")
    public Result<Map<String, Object>> update(@RequestBody(required = false) Map<String, Object> payload) {
        return Result.ok(agentConfigService.updateSettings(payload, currentUser()));
    }

    @PutMapping("/prompts/{key}")
    @AuditLog(module = "Agent配置", action = "修改提示词")
    @Operation(summary = "保存提示词（校验必需占位符；与内置默认一致时自动取消自定义）")
    public Result<Map<String, Object>> updatePrompt(@PathVariable String key,
                                                    @RequestBody(required = false) Map<String, Object> payload) {
        String text = payload == null || payload.get("text") == null ? null : String.valueOf(payload.get("text"));
        return Result.ok(agentConfigService.updatePrompt(key, text, currentUser()));
    }

    @DeleteMapping("/prompts/{key}")
    @AuditLog(module = "Agent配置", action = "恢复默认提示词")
    @Operation(summary = "恢复单个提示词为内置默认")
    public Result<Map<String, Object>> resetPrompt(@PathVariable String key) {
        return Result.ok(agentConfigService.resetPrompt(key, currentUser()));
    }

    @DeleteMapping("/overrides")
    @AuditLog(module = "Agent配置", action = "恢复全部默认配置")
    @Operation(summary = "清除全部数据库覆盖项（模型参数、API Key、检索策略与提示词）并回退环境变量与内置默认值")
    public Result<Map<String, Object>> resetOverrides() {
        return Result.ok(agentConfigService.resetOverrides(currentUser()));
    }

    @PostMapping("/test")
    @Operation(summary = "测试当前已保存配置的连通性（chat / embedding / rerank）")
    public Result<Map<String, Object>> test(@RequestBody(required = false) Map<String, Object> payload) {
        String target = payload == null || payload.get("target") == null ? null : String.valueOf(payload.get("target"));
        return Result.ok(agentConfigService.testConnection(target));
    }

    private LoginUser currentUser() {
        return SecurityUtils.currentUserOrNull();
    }
}
