package com.cqust.campus.ai.intent;

import com.cqust.campus.ai.AiModelFactory;
import com.cqust.campus.ai.config.PromptRegistry;
import dev.langchain4j.model.chat.ChatModel;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 意图识别单测：规则五类、LLM 小样本兜底与失败降级。
 */
@ExtendWith(MockitoExtension.class)
class IntentClassifierTest {

    @Mock
    private AiModelFactory aiModelFactory;
    @Mock
    private ChatModel chatModel;

    private IntentClassifier classifier;

    @BeforeEach
    void setUp() {
        classifier = new IntentClassifier(aiModelFactory, new PromptRegistry());
    }

    @Test
    void rulesClassifyFiveIntentsWithoutModel() {
        assertEquals("POLICY_QA", classifier.classify("国家助学金申请条件是什么").intent());
        assertEquals("PROGRESS_QUERY", classifier.classify("我的助学金申请审批到哪一步了").intent());
        assertEquals("MATERIAL_PREP", classifier.classify("申请需要准备哪些材料").intent());
        assertEquals("PROCESS_APPLY", classifier.classify("助学金怎么申请").intent());
        assertEquals("OTHER", classifier.classify("你好").intent());
        verifyNoInteractions(aiModelFactory);
    }

    @Test
    void llmFewShotHandlesUnmatchedPhrasing() {
        when(aiModelFactory.chatModel()).thenReturn(chatModel);
        when(chatModel.chat(anyString())).thenReturn("POLICY_QA");

        IntentResult result = classifier.classify("我想了解一下助学金的事情");

        assertEquals("POLICY_QA", result.intent());
        assertEquals("LLM", result.method());
    }

    @Test
    void fallsBackToOtherWhenModelFails() {
        when(aiModelFactory.chatModel()).thenReturn(chatModel);
        when(chatModel.chat(anyString())).thenThrow(new RuntimeException("down"));

        IntentResult result = classifier.classify("今天天气如何");

        assertEquals("OTHER", result.intent());
        assertEquals("FALLBACK", result.method());
    }
}
