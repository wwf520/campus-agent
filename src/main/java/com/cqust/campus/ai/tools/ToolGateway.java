package com.cqust.campus.ai.tools;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.langchain4j.agent.tool.ToolSpecification;
import dev.langchain4j.agent.tool.ToolSpecifications;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 工具网关（P2-07）：统一执行入口 + 失败码包装；工具名→服务方法白名单映射，模型无法直接触达数据库。
 */
@Component
public class ToolGateway {

    private final CampusTools tools;
    private final ObjectMapper objectMapper;
    private final List<ToolSpecification> specifications;

    public ToolGateway(CampusTools tools, ObjectMapper objectMapper) {
        this.tools = tools;
        this.objectMapper = objectMapper;
        this.specifications = ToolSpecifications.toolSpecificationsFrom(tools);
    }

    public List<ToolSpecification> specifications() {
        return specifications;
    }

    public ToolExecutionResult execute(String toolName, String argumentsJson) {
        long start = System.currentTimeMillis();
        try {
            JsonNode args = parse(argumentsJson);
            String output = switch (toolName) {
                case "matchProcess" -> tools.matchProcess(text(args, "query"));
                case "checkEligibility" -> tools.checkEligibility(text(args, "itemCode"),
                        text(args, "grade"), text(args, "college"),
                        text(args, "difficultyLevel"), text(args, "enrollmentStatus"));
                case "getMaterialChecklist" -> tools.getMaterialChecklist(text(args, "itemCode"));
                case "validateMaterials" -> tools.validateMaterials(text(args, "itemCode"),
                        text(args, "providedMaterials"));
                case "prefillForm" -> tools.prefillForm(text(args, "itemCode"),
                        text(args, "grade"), text(args, "college"), text(args, "difficultyLevel"),
                        text(args, "enrollmentStatus"), text(args, "leaveType"), text(args, "timeRange"));
                case "submitApplication" -> tools.submitApplication(text(args, "itemCode"),
                        text(args, "formSummary"));
                case "queryProgress" -> tools.queryProgress(text(args, "applicationId"));
                default -> null;
            };
            if (output == null) {
                return new ToolExecutionResult(toolName, false, ToolErrorCode.NOT_FOUND.name(),
                        "未知工具：" + toolName + "，未执行任何操作。", null, elapsed(start));
            }
            JsonNode node = objectMapper.readTree(output);
            return new ToolExecutionResult(toolName,
                    node.path("success").asBoolean(false),
                    node.path("code").asText("OK"),
                    node.path("message").asText(""),
                    output, elapsed(start));
        } catch (Exception e) {
            return new ToolExecutionResult(toolName, false, ToolErrorCode.SYSTEM.name(),
                    "工具执行异常，请稍后重试。", null, elapsed(start));
        }
    }

    private JsonNode parse(String json) {
        try {
            return json == null || json.isBlank()
                    ? objectMapper.createObjectNode()
                    : objectMapper.readTree(json);
        } catch (Exception e) {
            return objectMapper.createObjectNode();
        }
    }

    private String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value == null || value.isNull() ? null : value.asText();
    }

    private int elapsed(long start) {
        return (int) Math.max(System.currentTimeMillis() - start, 0);
    }
}
