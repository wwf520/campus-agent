package com.cqust.campus.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 问答检索日志：回答状态与最高相关性得分，供驾驶舱命中率与日志评测页统计。
 */
@Data
@TableName("qa_retrieval_log")
public class QaRetrievalLog {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long sessionId;
    private Long messageId;
    private Long userId;
    private String question;
    private String rewrittenQuestion;
    private String intent;
    private String topChunks;
    private BigDecimal topScore;
    /** 1=正常 2=低置信 3=未命中 */
    private Integer answerStatus;
    private Integer latencyMs;
    private String model;
    private LocalDateTime createdAt;
}
