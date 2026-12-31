package com.cqust.campus.service;

import com.cqust.campus.common.api.ErrorCode;
import com.cqust.campus.common.exception.BusinessException;
import com.cqust.campus.domain.entity.ChatMessage;
import com.cqust.campus.domain.entity.ChatSession;
import com.cqust.campus.domain.entity.QaFeedback;
import com.cqust.campus.mapper.ChatMessageMapper;
import com.cqust.campus.mapper.ChatSessionMapper;
import com.cqust.campus.mapper.QaFeedbackMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 反馈服务单测：消息归属校验、角色校验与"保留最近一次"覆盖写入。
 */
@ExtendWith(MockitoExtension.class)
class ChatFeedbackServiceTest {

    @Mock
    private QaFeedbackMapper feedbackMapper;
    @Mock
    private ChatMessageMapper messageMapper;
    @Mock
    private ChatSessionMapper sessionMapper;

    private ChatFeedbackService service;

    @BeforeEach
    void setUp() {
        service = new ChatFeedbackService(feedbackMapper, messageMapper, sessionMapper);
    }

    private ChatMessage message(long id, long sessionId, String role) {
        ChatMessage message = new ChatMessage();
        message.setId(id);
        message.setSessionId(sessionId);
        message.setRole(role);
        return message;
    }

    @Test
    void submitsFeedbackForOwnAssistantMessage() {
        when(messageMapper.selectById(9L)).thenReturn(message(9L, 3L, "assistant"));
        ChatSession session = new ChatSession();
        session.setId(3L);
        session.setUserId(1L);
        when(sessionMapper.selectById(3L)).thenReturn(session);
        when(feedbackMapper.insert(any(QaFeedback.class))).thenReturn(1);

        service.submit(1L, 9L, 1, null, "很有帮助");

        verify(feedbackMapper).delete(any());
        verify(feedbackMapper).insert(any(QaFeedback.class));
    }

    @Test
    void rejectsForeignSession() {
        when(messageMapper.selectById(9L)).thenReturn(message(9L, 3L, "assistant"));
        ChatSession session = new ChatSession();
        session.setId(3L);
        session.setUserId(2L);
        when(sessionMapper.selectById(3L)).thenReturn(session);

        BusinessException error = assertThrows(BusinessException.class,
                () -> service.submit(1L, 9L, 1, null, null));

        assertEquals(ErrorCode.FORBIDDEN.getCode(), error.getCode());
    }

    @Test
    void rejectsUserMessageFeedback() {
        when(messageMapper.selectById(9L)).thenReturn(message(9L, 3L, "user"));

        BusinessException error = assertThrows(BusinessException.class,
                () -> service.submit(1L, 9L, 1, null, null));

        assertEquals(ErrorCode.PARAM_ERROR.getCode(), error.getCode());
    }
}
