package com.cqust.campus.service;

/** 办件提交结果：duplicate=true 表示命中重复提交，返回已存在的进行中办件。 */
public record ApplicationSubmitResult(
        long applicationId,
        String appNo,
        int status,
        String statusText,
        int currentStepNo,
        String deadlineDate,
        String itemName,
        boolean duplicate,
        String message) {
}
