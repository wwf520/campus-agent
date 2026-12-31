package com.cqust.campus.service;

import com.cqust.campus.common.api.ErrorCode;
import com.cqust.campus.common.exception.BusinessException;
import com.cqust.campus.domain.entity.ChatMessage;
import com.cqust.campus.domain.entity.ChatSession;
import com.cqust.campus.mapper.ChatMessageMapper;
import com.cqust.campus.mapper.ChatSessionMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 会话服务单测：默认会话、首问标题、归属校验与上下文顺序。
 */
@ExtendWith(MockitoExtension.class)
class ChatSessionServiceTest {

    @Mock
    private ChatSessionMapper sessionMapper;
    @Mock
    private ChatMessageMapper messageMapper;

    private ChatSessionService service;

    @BeforeEach
    void setUp() {
        service = new ChatSessionService(sessionMapper, messageMapper,
                org.mockito.Mockito.mock(org.springframework.data.redis.core.StringRedisTemplate.class));
    }

    @Test
    void createsSessionWithDefaults() {
        service.create(7L);

        ArgumentCaptor<ChatSession> captor = ArgumentCaptor.forClass(ChatSession.class);
        verify(sessionMapper).insert(captor.capture());
        ChatSession session = captor.getValue();
        assertEquals(7L, session.getUserId());
        assertEquals("新会话", session.getTitle());
        assertEquals(0, session.getMessageCount());
        assertEquals(1, session.getStatus());
        assertEquals(32, session.getSessionNo().length());
    }

    @Test
    void firstUserMessageBecomesSessionTitle() {
        ChatSession session = new ChatSession();
        session.setId(1L);
        session.setUserId(7L);
        session.setMessageCount(0);
        when(messageMapper.insert(any(ChatMessage.class))).thenReturn(1);
        when(sessionMapper.updateById(any(ChatSession.class))).thenReturn(1);

        service.appendUserMessage(session, "助学金申请条件是什么");

        assertEquals("助学金申请条件是什么", session.getTitle());
        assertEquals(1, session.getMessageCount());
        verify(messageMapper).insert(any(ChatMessage.class));
    }

    @Test
    void attachesIntentAndSlotsToMessage() {
        when(messageMapper.updateById(any(ChatMessage.class))).thenReturn(1);

        service.attachAnalysis(5L, "POLICY_QA", "{\"grade\":\"2023级\"}");

        org.mockito.ArgumentCaptor<ChatMessage> captor = org.mockito.ArgumentCaptor.forClass(ChatMessage.class);
        verify(messageMapper).updateById(captor.capture());
        assertEquals(5L, captor.getValue().getId());
        assertEquals("POLICY_QA", captor.getValue().getIntent());
        assertEquals("{\"grade\":\"2023级\"}", captor.getValue().getSlotsJson());
    }

    @Test
    void rejectsForeignSession() {
        ChatSession session = new ChatSession();
        session.setId(5L);
        session.setUserId(8L);
        when(sessionMapper.selectById(5L)).thenReturn(session);

        BusinessException error = assertThrows(BusinessException.class,
                () -> service.requireOwned(7L, 5L));

        assertEquals(ErrorCode.FORBIDDEN.getCode(), error.getCode());
    }

    @Test
    void rejectsMissingSession() {
        when(sessionMapper.selectById(5L)).thenReturn(null);

        BusinessException error = assertThrows(BusinessException.class,
                () -> service.requireOwned(7L, 5L));

        assertEquals(ErrorCode.NOT_FOUND.getCode(), error.getCode());
    }


    @Test
    void deleteRemovesOwnedSessionAndMemory() {
        com.cqust.campus.domain.entity.ChatSession session = new com.cqust.campus.domain.entity.ChatSession();
        session.setId(5L);
        session.setUserId(7L);
        when(sessionMapper.selectById(5L)).thenReturn(session);

        service.delete(7L, 5L);

        verify(sessionMapper).deleteById(5L);
    }

    @Test
    void deleteRejectsOtherUser() {
        com.cqust.campus.domain.entity.ChatSession session = new com.cqust.campus.domain.entity.ChatSession();
        session.setId(5L);
        session.setUserId(8L);
        when(sessionMapper.selectById(5L)).thenReturn(session);

        org.junit.jupiter.api.Assertions.assertThrows(
                com.cqust.campus.common.exception.BusinessException.class,
                () -> service.delete(7L, 5L));
        verify(sessionMapper, org.mockito.Mockito.never()).deleteById(5L);
    }
}
