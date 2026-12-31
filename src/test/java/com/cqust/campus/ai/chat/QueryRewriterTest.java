package com.cqust.campus.ai.chat;

import com.cqust.campus.ai.AiModelFactory;
import com.cqust.campus.ai.config.PromptRegistry;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.model.chat.ChatModel;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 查询改写单测：首轮跳过、多轮补全、失败回退与输出清洗。
 */
@ExtendWith(MockitoExtension.class)
class QueryRewriterTest {

    @Mock
    private AiModelFactory aiModelFactory;
    @Mock
    private ChatModel chatModel;

    private QueryRewriter rewriter;

    @BeforeEach
    void setUp() {
        rewriter = new QueryRewriter(aiModelFactory, new PromptRegistry());
    }

    @Test
    void returnsOriginalQuestionOnFirstTurn() {
        assertEquals("助学金申请条件", rewriter.rewrite("助学金申请条件", List.of()));
        verifyNoInteractions(aiModelFactory);
    }

    @Test
    void rewritesFollowUpIntoStandaloneQuestion() {
        List<ChatMessage> history = List.of(
                UserMessage.from("国家助学金怎么申请"),
                AiMessage.from("通过智办校园平台提交申请，经学院初审、学校复审。"));
        when(aiModelFactory.chatModel()).thenReturn(chatModel);
        when(chatModel.chat(anyString())).thenReturn("国家助学金申请条件是什么？");

        String rewritten = rewriter.rewrite("那条件呢", history);

        assertEquals("国家助学金申请条件是什么？", rewritten);
        verify(chatModel).chat(contains("那条件呢"));
    }

    @Test
    void fallsBackToOriginalWhenModelFails() {
        List<ChatMessage> history = List.of(UserMessage.from("国家助学金怎么申请"));
        when(aiModelFactory.chatModel()).thenReturn(chatModel);
        when(chatModel.chat(anyString())).thenThrow(new RuntimeException("down"));

        assertEquals("那条件呢", rewriter.rewrite("那条件呢", history));
    }

    @Test
    void stripsQuotesAndPrefixesFromModelOutput() {
        List<ChatMessage> history = List.of(UserMessage.from("国家助学金怎么申请"));
        when(aiModelFactory.chatModel()).thenReturn(chatModel);
        when(chatModel.chat(anyString())).thenReturn("改写后：“国家助学金申请条件是什么？”");

        assertEquals("国家助学金申请条件是什么？", rewriter.rewrite("那条件呢", history));
    }
}
