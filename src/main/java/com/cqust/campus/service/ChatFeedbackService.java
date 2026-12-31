package com.cqust.campus.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.cqust.campus.common.api.ErrorCode;
import com.cqust.campus.common.exception.BusinessException;
import com.cqust.campus.domain.entity.ChatMessage;
import com.cqust.campus.domain.entity.ChatSession;
import com.cqust.campus.domain.entity.QaFeedback;
import com.cqust.campus.mapper.ChatMessageMapper;
import com.cqust.campus.mapper.ChatSessionMapper;
import com.cqust.campus.mapper.QaFeedbackMapper;
import org.springframework.stereotype.Service;

import java.util.Objects;

/**
 * 回答满意度反馈（P2-09）：仅能评价本人会话中的助手消息，同一消息保留最近一次评价。
 */
@Service
public class ChatFeedbackService {

    private final QaFeedbackMapper feedbackMapper;
    private final ChatMessageMapper messageMapper;
    private final ChatSessionMapper sessionMapper;

    public ChatFeedbackService(QaFeedbackMapper feedbackMapper,
                               ChatMessageMapper messageMapper,
                               ChatSessionMapper sessionMapper) {
        this.feedbackMapper = feedbackMapper;
        this.messageMapper = messageMapper;
        this.sessionMapper = sessionMapper;
    }

    public void submit(long userId, long messageId, int rating, String tags, String comment) {
        if (rating != 0 && rating != 1) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "满意度取值必须为 1（满意）或 0（不满意）");
        }
        ChatMessage message = messageMapper.selectById(messageId);
        if (message == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "消息不存在");
        }
        if (!"assistant".equals(message.getRole())) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "只能评价助手回答");
        }
        ChatSession session = sessionMapper.selectById(message.getSessionId());
        if (session == null || !Objects.equals(session.getUserId(), userId)) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "无权评价该消息");
        }
        feedbackMapper.delete(new QueryWrapper<QaFeedback>()
                .eq("message_id", messageId)
                .eq("user_id", userId));
        QaFeedback feedback = new QaFeedback();
        feedback.setMessageId(messageId);
        feedback.setSessionId(message.getSessionId());
        feedback.setUserId(userId);
        feedback.setRating(rating);
        feedback.setTags(tags);
        feedback.setComment(comment);
        feedbackMapper.insert(feedback);
    }
}
