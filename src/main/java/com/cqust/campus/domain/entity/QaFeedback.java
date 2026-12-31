package com.cqust.campus.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 回答满意度反馈表。
 */
@Data
@TableName("qa_feedback")
public class QaFeedback {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long messageId;
    private Long sessionId;
    private Long userId;
    /** 1=满意 0=不满意 */
    private Integer rating;
    private String tags;
    private String comment;
    private LocalDateTime createdAt;
}
