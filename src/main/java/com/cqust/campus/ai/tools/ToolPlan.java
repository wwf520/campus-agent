package com.cqust.campus.ai.tools;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** 工具规划结果：按调用顺序保存的工具结果与注入提示词的上下文文本。 */
public record ToolPlan(List<ToolExecutionResult> results) {

    public static ToolPlan empty() {
        return new ToolPlan(List.of());
    }

    public boolean isEmpty() {
        return results.isEmpty();
    }

    public String contextText() {
        if (results.isEmpty()) {
            return "";
        }
        return results.stream()
                .map(result -> "- 工具 " + result.tool() + "：" + result.message()
                        + (result.success() ? "" : "（失败码 " + result.code() + "）")
                        + "；返回=" + truncate(result.outputJson()))
                .collect(Collectors.joining("\n"));
    }

    public List<Map<String, Object>> summaries() {
        return results.stream().map(result -> {
            Map<String, Object> view = new LinkedHashMap<>();
            view.put("tool", result.tool());
            view.put("success", result.success());
            view.put("code", result.code());
            view.put("message", result.message());
            view.put("latencyMs", result.latencyMs());
            return view;
        }).toList();
    }

    private String truncate(String text) {
        if (text == null) {
            return "";
        }
        return text.length() > 600 ? text.substring(0, 600) + "…" : text;
    }
}
