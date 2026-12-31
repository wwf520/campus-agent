package com.cqust.campus.ai.tools;

import com.cqust.campus.ai.AiModelFactory;
import com.cqust.campus.ai.config.PromptRegistry;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.langchain4j.agent.tool.ToolExecutionRequest;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.response.ChatResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 工具规划单测：模型 Function Calling 执行与无选择时的确定性路由兜底。
 */
@ExtendWith(MockitoExtension.class)
class ToolPlannerTest {

    @Mock
    private AiModelFactory aiModelFactory;
    @Mock
    private ChatModel chatModel;
    @Mock
    private ToolGateway gateway;

    private ToolPlanner planner;

    @BeforeEach
    void setUp() {
        planner = new ToolPlanner(aiModelFactory, new PromptRegistry(), gateway, new ObjectMapper());
    }

    @Test
    void executesModelSelectedToolCalls() {
        when(aiModelFactory.chatModel()).thenReturn(chatModel);
        ToolExecutionRequest request = ToolExecutionRequest.builder()
                .name("matchProcess")
                .arguments("{\"query\":\"助学金\"}")
                .build();
        ChatResponse response = ChatResponse.builder()
                .aiMessage(AiMessage.builder().toolExecutionRequests(List.of(request)).build())
                .build();
        when(chatModel.chat(any(ChatRequest.class))).thenReturn(response);
        when(gateway.execute(eq("matchProcess"), anyString()))
                .thenReturn(new ToolExecutionResult("matchProcess", true, "OK", "匹配到 1 个", "{}", 3));

        ToolPlan plan = planner.plan("我想申请助学金", "PROCESS_APPLY", "{}", 1L);

        assertEquals(1, plan.results().size());
        verify(gateway).execute(eq("matchProcess"), contains("助学金"));
    }

    @Test
    void fallsBackToDeterministicRoutingForMaterialPreparation() {
        when(aiModelFactory.chatModel()).thenReturn(chatModel);
        ChatResponse response = ChatResponse.builder()
                .aiMessage(AiMessage.builder().text("").build())
                .build();
        when(chatModel.chat(any(ChatRequest.class))).thenReturn(response);
        String matchJson = "{\"success\":true,\"code\":\"OK\",\"message\":\"匹配到 1 个可办理事项\","
                + "\"data\":{\"items\":[{\"itemCode\":\"NATIONAL_GRANT\"}]}}";
        when(gateway.execute(eq("matchProcess"), anyString()))
                .thenReturn(new ToolExecutionResult("matchProcess", true, "OK", "匹配", matchJson, 2));
        when(gateway.execute(eq("getMaterialChecklist"), anyString()))
                .thenReturn(new ToolExecutionResult("getMaterialChecklist", true, "OK", "材料 3 项", "{}", 2));

        ToolPlan plan = planner.plan("申请助学金需要什么材料", "MATERIAL_PREP", "{}", 1L);

        assertEquals(2, plan.results().size());
        verify(gateway).execute(eq("getMaterialChecklist"), contains("NATIONAL_GRANT"));
    }

    @Test
    void chainsPrefillFormForProcessApplyWhenModelOnlyMatches() {
        when(aiModelFactory.chatModel()).thenReturn(chatModel);
        ToolExecutionRequest request = ToolExecutionRequest.builder()
                .name("matchProcess")
                .arguments("{\"query\":\"助学金\"}")
                .build();
        ChatResponse response = ChatResponse.builder()
                .aiMessage(AiMessage.builder().toolExecutionRequests(List.of(request)).build())
                .build();
        when(chatModel.chat(any(ChatRequest.class))).thenReturn(response);
        String matchJson = "{\"success\":true,\"code\":\"OK\",\"message\":\"匹配到 1 个可办理事项\","
                + "\"data\":{\"items\":[{\"itemId\":1,\"itemCode\":\"NATIONAL_GRANT\"}]}}";
        when(gateway.execute(eq("matchProcess"), anyString()))
                .thenReturn(new ToolExecutionResult("matchProcess", true, "OK", "匹配", matchJson, 2));
        when(gateway.execute(eq("prefillForm"), anyString()))
                .thenReturn(new ToolExecutionResult("prefillForm", true, "OK", "草稿已写入", "{}", 2));

        ToolPlan plan = planner.plan("我是2023级想申请助学金", "PROCESS_APPLY",
                "{\"grade\":\"2023级\"}", 1L, 9L);

        assertEquals(2, plan.results().size());
        verify(gateway).execute(eq("prefillForm"), contains("NATIONAL_GRANT"));
        verify(gateway).execute(eq("prefillForm"), contains("2023级"));
    }
}
