package com.cqust.campus.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 办件申请表。
 */
@Data
@TableName("biz_application")
public class BizApplication {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String appNo;
    private Long userId;
    private Long itemId;
    private String academicYear;
    private Integer status;
    private Integer currentStepNo;
    private String formData;
    private LocalDate deadlineDate;
    private LocalDateTime submittedAt;
    private LocalDateTime finishedAt;
    private String rejectReason;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
