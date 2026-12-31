package com.cqust.campus.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 事项适用条件表（流程匹配规则）。
 */
@Data
@TableName("biz_condition")
public class BizCondition {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long itemId;
    private String conditionType;
    private String operator;
    private String valueJson;
    private String description;
    private LocalDateTime createdAt;
}
