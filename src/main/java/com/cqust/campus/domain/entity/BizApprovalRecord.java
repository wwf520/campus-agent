package com.cqust.campus.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 审批流转记录表：动作 1同意 2驳回 3转交 4撤回 5重提。
 */
@Data
@TableName("biz_approval_record")
public class BizApprovalRecord {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long applicationId;
    private Integer stepNo;
    private String stepName;
    private Long handlerUserId;
    private Integer action;
    private String remark;
    private LocalDateTime handledAt;
    private LocalDateTime createdAt;
}
