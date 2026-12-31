package com.cqust.campus.ai.tools;

import com.cqust.campus.mapper.BizApplicationMapper;
import com.cqust.campus.mapper.BizItemMapper;
import com.cqust.campus.mapper.BizItemMaterialMapper;
import com.cqust.campus.service.ApplicationPrecheckService;
import com.cqust.campus.service.ConversationFormDraftService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.when;

/**
 * 工具网关单测：未知工具与异常兜底的可读失败码。
 */
class ToolGatewayTest {

    private CampusTools realTools() {
        return new CampusTools(mock(BizItemMapper.class), mock(BizItemMaterialMapper.class),
                mock(BizApplicationMapper.class), new ObjectMapper(),
                mock(ConversationFormDraftService.class), mock(ApplicationPrecheckService.class));
    }

    @Test
    void unknownToolReturnsReadableFailure() {
        ToolGateway gateway = new ToolGateway(realTools(), new ObjectMapper());

        ToolExecutionResult result = gateway.execute("deleteDatabase", "{}");

        assertFalse(result.success());
        assertEquals("NOT_FOUND", result.code());
        assertTrue(result.message().contains("未知工具"));
    }

    @Test
    void toolExceptionWrappedAsSystemFailure() {
        CampusTools spyTools = spy(realTools());
        when(spyTools.matchProcess(anyString())).thenThrow(new RuntimeException("boom"));
        ToolGateway gateway = new ToolGateway(spyTools, new ObjectMapper());

        ToolExecutionResult result = gateway.execute("matchProcess", "{\"query\":\"助学金\"}");

        assertFalse(result.success());
        assertEquals("SYSTEM", result.code());
        assertTrue(result.message().contains("工具执行异常"));
    }
}
