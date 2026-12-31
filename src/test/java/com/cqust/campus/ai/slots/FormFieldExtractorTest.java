package com.cqust.campus.ai.slots;

import com.cqust.campus.ai.AiModelFactory;
import com.cqust.campus.ai.config.PromptRegistry;
import dev.langchain4j.model.chat.ChatModel;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 申请表字段抽取测试：手机号/银行卡号/选项/日期走规则，理由等自由文本走 LLM，非法值丢弃。
 */
@ExtendWith(MockitoExtension.class)
class FormFieldExtractorTest {

    @Mock
    private AiModelFactory aiModelFactory;
    @Mock
    private ChatModel chatModel;

    private final ObjectMapper objectMapper = new ObjectMapper();
    private FormFieldExtractor extractor;

    @BeforeEach
    void setUp() {
        extractor = new FormFieldExtractor(aiModelFactory, new PromptRegistry(), objectMapper);
    }

    private Map<String, Object> field(String key, String label, String type, List<String> options) {
        Map<String, Object> field = new LinkedHashMap<>();
        field.put("key", key);
        field.put("label", label);
        field.put("type", type);
        field.put("options", options == null ? new ArrayList<>() : options);
        return field;
    }

    @Test
    void extractsPhoneAndBankCardByRulesThenLlmForRest() {
        when(aiModelFactory.chatModel()).thenReturn(chatModel);
        when(chatModel.chat(anyString())).thenReturn("{}");
        List<Map<String, Object>> fields = List.of(
                field("phone", "联系电话", "phonenum", null),
                field("bankCard", "资助发放银行卡号", "text", null),
                field("reason", "申请理由", "textarea", null));

        Map<String, String> result = extractor.extract(
                "我的电话是13800001111，资助发放银行卡号 6222021234567890123", fields);

        assertEquals("13800001111", result.get("phone"));
        assertEquals("6222021234567890123", result.get("bankCard"));
        assertFalse(result.containsKey("reason"));
    }

    @Test
    void extractsSelectAndDatesByRulesWithoutCallingLlm() {
        int year = LocalDate.now().getYear();
        List<Map<String, Object>> fields = List.of(
                field("leaveType", "请假类型", "select", List.of("病假", "事假", "公假")),
                field("startDate", "开始日期", "date", null),
                field("endDate", "结束日期", "date", null));

        Map<String, String> result = extractor.extract("病假，12月20日到12月22日", fields);

        assertEquals("病假", result.get("leaveType"));
        assertEquals(year + "-12-20", result.get("startDate"));
        assertEquals(year + "-12-22", result.get("endDate"));
        verify(aiModelFactory, never()).chatModel();
    }

    @Test
    void extractsReasonByLlmAndDropsInvalidPhone() {
        when(aiModelFactory.chatModel()).thenReturn(chatModel);
        when(chatModel.chat(anyString())).thenReturn(
                "{\"reason\":\"家里今年遭受洪灾，父母务农收入锐减\",\"phone\":\"12345\"}");
        List<Map<String, Object>> fields = List.of(
                field("reason", "申请理由", "textarea", null),
                field("phone", "联系电话", "phonenum", null));

        Map<String, String> result = extractor.extract("家里今年遭受洪灾，父母务农收入锐减", fields);

        assertEquals("家里今年遭受洪灾，父母务农收入锐减", result.get("reason"));
        assertFalse(result.containsKey("phone"));
    }

    @Test
    void llmFailureFallsBackToRuleResult() {
        when(aiModelFactory.chatModel()).thenThrow(new RuntimeException("model down"));
        List<Map<String, Object>> fields = List.of(
                field("phone", "联系电话", "phonenum", null),
                field("reason", "申请理由", "textarea", null));

        Map<String, String> result = extractor.extract("联系电话 13900002222，想申请助学金", fields);

        assertEquals("13900002222", result.get("phone"));
        assertFalse(result.containsKey("reason"));
        assertTrue(result.size() == 1);
    }
}
