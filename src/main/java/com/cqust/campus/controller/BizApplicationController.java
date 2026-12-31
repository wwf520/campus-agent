package com.cqust.campus.controller;

import com.cqust.campus.common.api.Result;
import com.cqust.campus.common.audit.AuditLog;
import com.cqust.campus.common.util.SecurityUtils;
import com.cqust.campus.service.ApplicationSubmitResult;
import com.cqust.campus.service.ApplicationSubmitService;
import com.cqust.campus.service.ChatSessionService;
import com.cqust.campus.service.ConversationFormDraftService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 办件提交（P3-07）：编号生成、幂等锁与状态机初始化。
 * 支持表单页确认提交时携带已备材料与来源会话，提交成功后清理对话表单草稿。
 */
@RestController
@RequestMapping("/api/v1/biz")
@Tag(name = "办件链路")
public class BizApplicationController {

    private final ApplicationSubmitService applicationSubmitService;
    private final ConversationFormDraftService formDraftService;
    private final ChatSessionService chatSessionService;

    public BizApplicationController(ApplicationSubmitService applicationSubmitService,
                                    ConversationFormDraftService formDraftService,
                                    ChatSessionService chatSessionService) {
        this.applicationSubmitService = applicationSubmitService;
        this.formDraftService = formDraftService;
        this.chatSessionService = chatSessionService;
    }

    @PostMapping("/items/{id}/applications")
    @AuditLog(module = "办件链路", action = "提交办件")
    @Operation(summary = "提交办件：必填/格式校验 → 资格校验 → 材料完整性校验 → Redis 幂等锁 → 重复提交返回原办件")
    public Result<ApplicationSubmitResult> submit(@PathVariable Long id,
                                                  @RequestBody(required = false) Map<String, Object> body) {
        long userId = SecurityUtils.currentUser().getId();
        Map<String, String> values = new LinkedHashMap<>();
        List<String> providedMaterials = new ArrayList<>();
        Map<Long, Long> attachments = new LinkedHashMap<>();
        Long sessionId = null;
        if (body != null) {
            Object rawValues = body.get("values");
            if (rawValues instanceof Map<?, ?> map) {
                map.forEach((key, value) -> {
                    if (key != null && value != null) {
                        values.put(String.valueOf(key), String.valueOf(value));
                    }
                });
                Object rawMaterials = body.get("providedMaterials");
                if (rawMaterials instanceof List<?> list) {
                    list.stream().filter(Objects::nonNull).map(String::valueOf)
                            .filter(text -> !text.isBlank()).forEach(providedMaterials::add);
                }
                sessionId = parseLong(body.get("sessionId"));
            } else {
                body.forEach((key, value) -> {
                    if (key != null && value != null && !(value instanceof Map) && !(value instanceof List)) {
                        values.put(String.valueOf(key), String.valueOf(value));
                    }
                });
            }
            Object rawAttachments = body.get("attachments");
            if (rawAttachments instanceof List<?> list) {
                for (Object item : list) {
                    if (item instanceof Map<?, ?> map) {
                        Long materialId = parseLong(map.get("materialId"));
                        Long attachmentId = parseLong(map.get("attachmentId"));
                        if (materialId != null && attachmentId != null) {
                            attachments.put(materialId, attachmentId);
                        }
                    }
                }
            }
        }
        ApplicationSubmitResult result = applicationSubmitService.submit(userId, id, values,
                providedMaterials.isEmpty() ? null : providedMaterials,
                attachments.isEmpty() ? null : attachments);
        if (!result.duplicate() && sessionId != null) {
            try {
                chatSessionService.requireOwned(userId, sessionId);
                formDraftService.clear(sessionId, id);
            } catch (Exception ignored) {
                // 草稿清理失败不影响已成功的提交
            }
        }
        return Result.ok(result);
    }

    private Long parseLong(Object raw) {
        if (raw instanceof Number number) {
            return number.longValue();
        }
        if (raw instanceof String text && !text.isBlank()) {
            try {
                return Long.parseLong(text.trim());
            } catch (NumberFormatException ignored) {
                // 非法会话编号按未携带处理
            }
        }
        return null;
    }
}
