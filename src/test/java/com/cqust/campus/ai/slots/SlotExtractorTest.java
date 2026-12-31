package com.cqust.campus.ai.slots;

import com.cqust.campus.ai.AiModelFactory;
import com.cqust.campus.ai.config.PromptRegistry;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.langchain4j.model.chat.ChatModel;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

/**
 * 槽位抽取单测：正则预填、LLM 补齐、取值校验与追问槽位计算。
 */
@ExtendWith(MockitoExtension.class)
class SlotExtractorTest {

    @Mock
    private AiModelFactory aiModelFactory;
    @Mock
    private ChatModel chatModel;

    private SlotExtractor extractor;

    @BeforeEach
    void setUp() {
        extractor = new SlotExtractor(aiModelFactory, new PromptRegistry(), new ObjectMapper());
    }

    private void stubLlm(String json) {
        when(aiModelFactory.chatModel()).thenReturn(chatModel);
        when(chatModel.chat(anyString())).thenReturn(json);
    }

    @Test
    void extractsAllSlotsFromRichSentence() {
        stubLlm("{}");

        SlotResult result = extractor.extract(
                "我是计算机科学与工程学院2023级本科生，家庭经济特别困难，在读，想请病假，3月1日至3月5日",
                "PROCESS_APPLY");

        assertEquals("2023级", result.grade());
        assertEquals("计算机科学与工程学院", result.college());
        assertEquals("特别困难", result.difficultyLevel());
        assertEquals("病假", result.leaveType());
        assertTrue(result.timeRange().contains("3月1日"));
        assertEquals("在读", result.enrollmentStatus());
        assertTrue(result.missing().isEmpty());
    }

    @Test
    void llmFillsSlotsMissedByRegex() {
        stubLlm("{\"grade\":\"2024级\",\"college\":\"外国语学院\",\"enrollmentStatus\":\"在读\"}");

        SlotResult result = extractor.extract("我是外国语学院的学生", "MATERIAL_PREP");

        assertEquals("2024级", result.grade());
        assertEquals("外国语学院", result.college());
        assertEquals("在读", result.enrollmentStatus());
    }

    @Test
    void discardsInvalidValuesFromModel() {
        stubLlm("{\"grade\":\"大三\",\"difficultyLevel\":\"很困难\",\"enrollmentStatus\":\"在读\"}");

        SlotResult result = extractor.extract("我大三了", "POLICY_QA");

        assertNull(result.grade());
        assertNull(result.difficultyLevel());
        assertEquals("在读", result.enrollmentStatus());
    }

    @Test
    void missingSlotsDependOnIntent() {
        stubLlm("{}");

        SlotResult result = extractor.extract("怎么申请助学金", "PROCESS_APPLY");

        assertEquals(Set.of("年级", "学院"), Set.copyOf(result.missing()));
    }

    @Test
    void leaveQuestionRequiresLeaveSlots() {
        stubLlm("{}");

        SlotResult result = extractor.extract("我要请假三天", "PROCESS_APPLY");

        assertTrue(result.missing().contains("请假类型"));
        assertTrue(result.missing().contains("起止时间"));
    }
}
