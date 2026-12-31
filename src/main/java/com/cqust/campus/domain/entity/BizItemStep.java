package com.cqust.campus.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 事项办理步骤表。
 */
@Data
@TableName("biz_item_step")
public class BizItemStep {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long itemId;
    private Integer stepNo;
    private String stepName;
    private Long handlerOrgId;
    /** 处理人类型：1部门 2角色 3成员 4申请人辅导员 5系统自动。 */
    private Integer handlerType;
    private Long handlerRoleId;
    private Long handlerUserId;
    private Integer handleMode;
    /** 节点类型：1发起 2审批 3系统自动。 */
    private Integer stepType;
    private String description;
    private String duration;
    private LocalDateTime createdAt;
}
