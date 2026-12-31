package com.cqust.campus.controller;

import com.cqust.campus.ai.intent.IntentClassifier;
import com.cqust.campus.ai.intent.IntentResult;
import com.cqust.campus.ai.slots.SlotExtractor;
import com.cqust.campus.ai.slots.SlotResult;
import com.cqust.campus.ai.tools.ToolContextHolder;
import com.cqust.campus.ai.tools.ToolExecutionResult;
import com.cqust.campus.ai.tools.ToolGateway;
import com.cqust.campus.common.api.Result;
import com.cqust.campus.common.audit.AuditLog;
import com.cqust.campus.common.util.SecurityUtils;
import com.cqust.campus.domain.entity.ChatMessage;
import com.cqust.campus.domain.entity.ChatSession;
import com.cqust.campus.service.ChatFeedbackService;
import com.cqust.campus.service.ChatSessionService;
import com.cqust.campus.service.ChatStreamService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.List;

/**
 * 智能咨询接口（P2-01/P2-02）：会话管理 + SSE 流式问答。
 */
@RestController
@RequestMapping("/api/v1/chat")
@Tag(name = "智能咨询")
public class ChatController {

    private final ChatSessionService chatSessionService;
    private final ChatStreamService chatStreamService;
    private final ChatFeedbackService chatFeedbackService;
    private final IntentClassifier intentClassifier;
    private final SlotExtractor slotExtractor;
    private final ToolGateway toolGateway;

    public ChatController(ChatSessionService chatSessionService,
                          ChatStreamService chatStreamService,
                          ChatFeedbackService chatFeedbackService,
                          IntentClassifier intentClassifier,
                          SlotExtractor slotExtractor,
                          ToolGateway toolGateway) {
        this.chatSessionService = chatSessionService;
        this.chatStreamService = chatStreamService;
        this.chatFeedbackService = chatFeedbackService;
        this.intentClassifier = intentClassifier;
        this.slotExtractor = slotExtractor;
        this.toolGateway = toolGateway;
    }

    @PostMapping("/messages/{id}/feedback")
    @Operation(summary = "提交回答满意度反馈：rating=1 满意 / 0 不满意（同一消息保留最近一次）")
    public Result<Boolean> feedback(@PathVariable Long id,
                                    @RequestParam int rating,
                                    @RequestParam(required = false) String tags,
                                    @RequestParam(required = false) String comment) {
        chatFeedbackService.submit(SecurityUtils.currentUser().getId(), id, rating, tags, comment);
        return Result.ok(true);
    }

    @PostMapping("/tool")
    @PreAuthorize("hasAuthority('eval:view')")
    @Operation(summary = "工具调用调试/评测：按名称执行 7 个 @Tool，返回失败码与可读话术")
    public Result<ToolExecutionResult> runTool(@RequestParam String name,
                                               @RequestParam(required = false) String args) {
        ToolContextHolder.set(SecurityUtils.currentUser().getId());
        try {
            return Result.ok(toolGateway.execute(name, args));
        } finally {
            ToolContextHolder.clear();
        }
    }

    @PostMapping("/intent")
    @PreAuthorize("hasAuthority('eval:view')")
    @Operation(summary = "意图识别调试/评测：规则优先 + LLM 小样本分类（5 类）")
    public Result<IntentResult> classifyIntent(@RequestParam String question) {
        return Result.ok(intentClassifier.classify(question));
    }

    @PostMapping("/slots")
    @PreAuthorize("hasAuthority('eval:view')")
    @Operation(summary = "槽位抽取调试/评测：6 类槽位与取值校验")
    public Result<SlotResult> extractSlots(@RequestParam String question,
                                           @RequestParam(defaultValue = "POLICY_QA") String intent) {
        return Result.ok(slotExtractor.extract(question, intent));
    }

    @PostMapping("/sessions")
    @Operation(summary = "创建咨询会话")
    public Result<ChatSession> createSession() {
        return Result.ok(chatSessionService.create(SecurityUtils.currentUser().getId()));
    }

    @GetMapping("/sessions")
    @Operation(summary = "我的会话列表（最近 30 条）")
    public Result<List<ChatSession>> sessions() {
        return Result.ok(chatSessionService.list(SecurityUtils.currentUser().getId()));
    }

    @GetMapping("/sessions/{id}/messages")
    @Operation(summary = "会话消息历史")
    public Result<List<ChatMessage>> messages(@PathVariable Long id) {
        return Result.ok(chatSessionService.messages(SecurityUtils.currentUser().getId(), id));
    }

    @DeleteMapping("/sessions/{id}")
    @AuditLog(module = "智能咨询", action = "删除会话")
    @Operation(summary = "删除会话（含消息，归属校验）")
    public Result<Void> deleteSession(@PathVariable Long id) {
        chatSessionService.delete(SecurityUtils.currentUser().getId(), id);
        return Result.ok(null);
    }

    @GetMapping(value = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @Operation(summary = "SSE 流式问答：检索 → 生成 → 引用落库（EventSource 可用 token 查询参数鉴权）")
    public SseEmitter stream(@RequestParam Long sessionId, @RequestParam String question) {
        return chatStreamService.stream(SecurityUtils.currentUser().getId(), sessionId, question);
    }
}
