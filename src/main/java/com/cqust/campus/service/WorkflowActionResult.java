package com.cqust.campus.service;

/** 审批动作结果：动作码、迁移后状态与可读消息。 */
public record WorkflowActionResult(
        long applicationId,
        String appNo,
        int action,
        String actionLabel,
        int status,
        String statusText,
        int currentStepNo,
        String message) {
}
