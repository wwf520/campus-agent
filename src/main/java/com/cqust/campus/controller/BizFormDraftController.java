package com.cqust.campus.controller;

import com.cqust.campus.common.api.Result;
import com.cqust.campus.common.util.SecurityUtils;
import com.cqust.campus.service.ChatSessionService;
import com.cqust.campus.service.ConversationFormDraftService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 会话表单草稿：对话抽取的槽位在表单页回填、核对与提交后清理。
 */
@RestController
@RequestMapping("/api/v1/biz")
@Tag(name = "办件链路")
public class BizFormDraftController {

    private final ConversationFormDraftService formDraftService;
    private final ChatSessionService chatSessionService;

    public BizFormDraftController(ConversationFormDraftService formDraftService,
                                  ChatSessionService chatSessionService) {
        this.formDraftService = formDraftService;
        this.chatSessionService = chatSessionService;
    }

    @GetMapping("/items/{id}/form-draft")
    @Operation(summary = "读取会话表单草稿：对话中已填字段、缺失项与对话填充字段键")
    public Result<Map<String, Object>> get(@PathVariable Long id, @RequestParam Long sessionId) {
        long userId = SecurityUtils.currentUser().getId();
        chatSessionService.requireOwned(userId, sessionId);
        Map<String, Object> draft = formDraftService.get(sessionId, id);
        return Result.ok(draft == null ? null : formDraftService.view(draft));
    }

    @DeleteMapping("/items/{id}/form-draft")
    @Operation(summary = "清除会话表单草稿（提交成功或用户放弃后清理）")
    public Result<Boolean> clear(@PathVariable Long id, @RequestParam Long sessionId) {
        long userId = SecurityUtils.currentUser().getId();
        chatSessionService.requireOwned(userId, sessionId);
        formDraftService.clear(sessionId, id);
        return Result.ok(true);
    }
}
