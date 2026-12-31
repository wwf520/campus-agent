package com.cqust.campus.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 办理节点提醒表（站内信/短信 Mock 的持久化记录）。
 */
@Data
@TableName("biz_reminder")
public class BizReminder {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long applicationId;
    private Long userId;
    private String reminderType;
    private String content;
    private LocalDateTime remindAt;
    private Integer status;
    private LocalDateTime sentAt;
    private LocalDateTime createdAt;
}
