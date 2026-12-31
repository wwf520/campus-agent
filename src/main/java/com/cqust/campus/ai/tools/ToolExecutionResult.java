package com.cqust.campus.ai.tools;

/** 单次工具调用结果：状态、失败码、可读话术、原始 JSON 与耗时。 */
public record ToolExecutionResult(
        String tool,
        boolean success,
        String code,
        String message,
        String outputJson,
        int latencyMs) {
}
