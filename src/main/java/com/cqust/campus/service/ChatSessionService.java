package com.cqust.campus.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.cqust.campus.common.api.ErrorCode;
import com.cqust.campus.common.exception.BusinessException;
import com.cqust.campus.domain.entity.ChatMessage;
import com.cqust.campus.domain.entity.ChatSession;
import com.cqust.campus.mapper.ChatMessageMapper;
import com.cqust.campus.mapper.ChatSessionMapper;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * 咨询会话与消息（P2-01）：创建、续聊、历史查询、删除与归属校验。
 */
@Service
public class ChatSessionService {

    private static final int TITLE_MAX = 20;
    private static final int SESSION_LIMIT = 30;
    private static final String MEMORY_KEY_PREFIX = "chat:memory:";

    private final ChatSessionMapper sessionMapper;
    private final ChatMessageMapper messageMapper;
    private final StringRedisTemplate redisTemplate;

    public ChatSessionService(ChatSessionMapper sessionMapper, ChatMessageMapper messageMapper,
                              StringRedisTemplate redisTemplate) {
        this.sessionMapper = sessionMapper;
        this.messageMapper = messageMapper;
        this.redisTemplate = redisTemplate;
    }

    public ChatSession create(Long userId) {
        ChatSession session = new ChatSession();
        session.setSessionNo(UUID.randomUUID().toString().replace("-", ""));
        session.setUserId(userId);
        session.setTitle("新会话");
        session.setMessageCount(0);
        session.setStatus(1);
        session.setLastActiveAt(LocalDateTime.now());
        sessionMapper.insert(session);
        return session;
    }

    public List<ChatSession> list(Long userId) {
        return sessionMapper.selectList(new QueryWrapper<ChatSession>()
                .eq("user_id", userId)
                .orderByDesc("last_active_at")
                .last("limit " + SESSION_LIMIT));
    }

    public ChatSession requireOwned(Long userId, long sessionId) {
        ChatSession session = sessionMapper.selectById(sessionId);
        if (session == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "会话不存在");
        }
        if (!Objects.equals(session.getUserId(), userId)) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "无权访问该会话");
        }
        return session;
    }

    public List<ChatMessage> messages(Long userId, long sessionId) {
        requireOwned(userId, sessionId);
        return messageMapper.selectList(new QueryWrapper<ChatMessage>()
                .eq("session_id", sessionId)
                .orderByAsc("id"));
    }

    /**
     * 删除会话（含消息级联），并清理 Redis 中的会话记忆。
     */
    public void delete(Long userId, long sessionId) {
        requireOwned(userId, sessionId);
        sessionMapper.deleteById(sessionId);
        redisTemplate.delete(MEMORY_KEY_PREFIX + sessionId);
    }

    public ChatMessage appendUserMessage(ChatSession session, String question) {
        ChatMessage message = new ChatMessage();
        message.setSessionId(session.getId());
        message.setRole("user");
        message.setContent(question);
        messageMapper.insert(message);
        if (session.getMessageCount() == null || session.getMessageCount() == 0) {
            session.setTitle(question.length() > TITLE_MAX ? question.substring(0, TITLE_MAX) : question);
        }
        touch(session);
        return message;
    }

    public ChatMessage appendAssistantMessage(ChatSession session, String content,
                                              String referencesJson, String retrievalInfo,
                                              Integer latencyMs) {
        ChatMessage message = new ChatMessage();
        message.setSessionId(session.getId());
        message.setRole("assistant");
        message.setContent(content);
        message.setReferencesJson(referencesJson);
        message.setRetrievalInfo(retrievalInfo);
        message.setLatencyMs(latencyMs);
        messageMapper.insert(message);
        touch(session);
        return message;
    }

    /** 回填用户消息的意图与槽位分析结果。 */
    public void attachAnalysis(long messageId, String intent, String slotsJson) {
        ChatMessage update = new ChatMessage();
        update.setId(messageId);
        update.setIntent(intent);
        update.setSlotsJson(slotsJson);
        messageMapper.updateById(update);
    }

    private void touch(ChatSession session) {
        session.setMessageCount((session.getMessageCount() == null ? 0 : session.getMessageCount()) + 1);
        session.setLastActiveAt(LocalDateTime.now());
        sessionMapper.updateById(session);
    }
}
