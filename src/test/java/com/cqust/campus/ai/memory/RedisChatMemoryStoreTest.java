package com.cqust.campus.ai.memory;

import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.UserMessage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Redis 会话记忆单测：消息 JSON 往返、缺失键与删除。
 */
@ExtendWith(MockitoExtension.class)
class RedisChatMemoryStoreTest {

    @Mock
    private StringRedisTemplate redisTemplate;
    @Mock
    private ValueOperations<String, String> valueOperations;

    private RedisChatMemoryStore store;

    @BeforeEach
    void setUp() {
        store = new RedisChatMemoryStore(redisTemplate);
    }

    @Test
    void roundTripsMessagesThroughRedisJson() {
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        List<ChatMessage> messages = List.of(
                UserMessage.from("助学金条件"),
                AiMessage.from("需要完成家庭经济困难认定"));

        store.updateMessages(42L, messages);

        ArgumentCaptor<String> json = ArgumentCaptor.forClass(String.class);
        verify(valueOperations).set(eq("chat:memory:42"), json.capture(), eq(Duration.ofDays(7)));

        when(valueOperations.get("chat:memory:42")).thenReturn(json.getValue());
        List<ChatMessage> loaded = store.getMessages(42L);

        assertEquals(2, loaded.size());
        assertInstanceOf(UserMessage.class, loaded.get(0));
        assertEquals("助学金条件", ((UserMessage) loaded.get(0)).singleText());
        assertInstanceOf(AiMessage.class, loaded.get(1));
        assertEquals("需要完成家庭经济困难认定", ((AiMessage) loaded.get(1)).text());
    }

    @Test
    void returnsEmptyWhenKeyMissing() {
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get("chat:memory:7")).thenReturn(null);

        assertTrue(store.getMessages(7L).isEmpty());
    }

    @Test
    void deletesMemoryKey() {
        store.deleteMessages(9L);

        verify(redisTemplate).delete("chat:memory:9");
    }
}
