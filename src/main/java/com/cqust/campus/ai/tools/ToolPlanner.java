package com.cqust.campus.ai.tools;

import com.cqust.campus.ai.AiModelFactory;
import com.cqust.campus.ai.config.PromptRegistry;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.langchain4j.agent.tool.ToolExecutionRequest;
import dev.langchain4j.data.message.SystemMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.response.ChatResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Function Calling 工具规划（P2-07）：让模型按工具规格选择调用；模型不支持或未选择时，
 * 按意图做确定性路由兜底（匹配事项 → 材料清单 / 进度查询），保证链路可用。
 */
@Component
public class ToolPlanner {

    private static final Logger log = LoggerFactory.getLogger(ToolPlanner.class);
    private static final Set<String> TOOL_INTENTS = Set.of("PROCESS_APPLY", "MATERIAL_PREP", "PROGRESS_QUERY");
    private static final List<String> SLOT_FIELDS = List.of(
            "grade", "college", "difficultyLevel", "enrollmentStatus", "leaveType", "timeRange");

    private final AiModelFactory aiModelFactory;
    private final PromptRegistry promptRegistry;
    private final ToolGateway gateway;
    private final ObjectMapper objectMapper;

    public ToolPlanner(AiModelFactory aiModelFactory, PromptRegistry promptRegistry,
                       ToolGateway gateway, ObjectMapper objectMapper) {
        this.aiModelFactory = aiModelFactory;
        this.promptRegistry = promptRegistry;
        this.gateway = gateway;
        this.objectMapper = objectMapper;
    }

    public ToolPlan plan(String question, String intent, String slotsJson, Long userId) {
        return plan(question, intent, slotsJson, userId, null);
    }

    public ToolPlan plan(String question, String intent, String slotsJson, Long userId, Long sessionId) {
        if (intent == null || !TOOL_INTENTS.contains(intent)) {
            return ToolPlan.empty();
        }
        ToolContextHolder.set(userId, sessionId);
        try {
            List<ToolExecutionResult> results = planByModel(question, intent, slotsJson);
            if (results.isEmpty()) {
                results = fallback(question, intent);
            }
            return new ToolPlan(ensureIntentTools(results, question, intent, slotsJson));
        } finally {
            ToolContextHolder.clear();
        }
    }

    /** 模型可能只选部分工具：按意图补齐必备工具，保证办理链路完整。 */
    private List<ToolExecutionResult> ensureIntentTools(List<ToolExecutionResult> results,
                                                        String question, String intent, String slotsJson) {
        List<ToolExecutionResult> merged = new ArrayList<>(results);
        boolean hasMatch = merged.stream().anyMatch(result -> "matchProcess".equals(result.tool()));
        if (!hasMatch && ("PROCESS_APPLY".equals(intent) || "MATERIAL_PREP".equals(intent))) {
            merged.add(gateway.execute("matchProcess",
                    toJson(Map.of("query", question == null ? "" : question))));
            hasMatch = true;
        }
        if ("MATERIAL_PREP".equals(intent)
                && merged.stream().noneMatch(result -> "getMaterialChecklist".equals(result.tool()))) {
            String itemCode = firstItemCode(merged);
            if (itemCode != null) {
                merged.add(gateway.execute("getMaterialChecklist", toJson(Map.of("itemCode", itemCode))));
            }
        }
        // 办理类问题确定性补齐“匹配 → 填表草稿”链路；提交留给学生在表单页确认
        if ("PROCESS_APPLY".equals(intent)
                && merged.stream().noneMatch(result -> "prefillForm".equals(result.tool()))) {
            String itemCode = firstItemCode(merged);
            if (itemCode != null) {
                merged.add(gateway.execute("prefillForm", toJson(prefillArgs(itemCode, slotsJson))));
            }
        }
        if ("PROGRESS_QUERY".equals(intent)
                && merged.stream().noneMatch(result -> "queryProgress".equals(result.tool()))) {
            merged.add(gateway.execute("queryProgress", "{}"));
        }
        return merged;
    }

    private List<ToolExecutionResult> planByModel(String question, String intent, String slotsJson) {
        try {
            ChatModel model = aiModelFactory.chatModel();
            String systemPrompt = promptRegistry.render("tool.planner",
                    Map.of("intent", intent, "slots", slotsJson == null ? "{}" : slotsJson));
            ChatRequest request = ChatRequest.builder()
                    .messages(List.of(
                            SystemMessage.from(systemPrompt),
                            UserMessage.from(question)))
                    .toolSpecifications(gateway.specifications())
                    .build();
            ChatResponse response = model.chat(request);
            List<ToolExecutionRequest> requests = response.aiMessage().toolExecutionRequests();
            if (requests == null || requests.isEmpty()) {
                return List.of();
            }
            List<ToolExecutionResult> results = new ArrayList<>();
            for (ToolExecutionRequest request1 : requests.stream().limit(2).toList()) {
                results.add(gateway.execute(request1.name(), request1.arguments()));
            }
            return results;
        } catch (Exception e) {
            log.warn("工具规划失败，尝试确定性路由: {}", e.getMessage());
            return List.of();
        }
    }

    private List<ToolExecutionResult> fallback(String question, String intent) {
        List<ToolExecutionResult> results = new ArrayList<>();
        if ("PROGRESS_QUERY".equals(intent)) {
            results.add(gateway.execute("queryProgress", "{}"));
            return results;
        }
        ToolExecutionResult matched = gateway.execute("matchProcess",
                toJson(Map.of("query", question == null ? "" : question)));
        results.add(matched);
        if ("MATERIAL_PREP".equals(intent)) {
            String itemCode = firstItemCode(matched.outputJson());
            if (itemCode != null) {
                results.add(gateway.execute("getMaterialChecklist",
                        toJson(Map.of("itemCode", itemCode))));
            }
        }
        return results;
    }

    private String firstItemCode(String outputJson) {
        try {
            JsonNode items = objectMapper.readTree(outputJson).path("data").path("items");
            if (items.isArray() && !items.isEmpty()) {
                return items.get(0).path("itemCode").asText(null);
            }
        } catch (Exception ignored) {
            // 保持兜底逻辑可用
        }
        return null;
    }

    private String firstItemCode(List<ToolExecutionResult> results) {
        return results.stream()
                .filter(result -> "matchProcess".equals(result.tool()))
                .map(result -> firstItemCode(result.outputJson()))
                .filter(code -> code != null)
                .findFirst()
                .orElse(null);
    }

    private Map<String, Object> prefillArgs(String itemCode, String slotsJson) {
        Map<String, Object> args = new LinkedHashMap<>();
        args.put("itemCode", itemCode);
        try {
            JsonNode node = objectMapper.readTree(slotsJson == null || slotsJson.isBlank() ? "{}" : slotsJson);
            for (String field : SLOT_FIELDS) {
                JsonNode value = node.get(field);
                if (value != null && !value.isNull() && !value.asText().isBlank()) {
                    args.put(field, value.asText());
                }
            }
        } catch (Exception ignored) {
            // 槽位解析失败时只带事项编码
        }
        return args;
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            return "{}";
        }
    }
}
