package com.cqust.campus.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * Agent 运行配置（模型/密钥/检索/提示词）：数据库覆盖项，未配置项回退环境变量与内置默认值。
 */
@Data
@TableName("sys_agent_config")
public class SysAgentConfig {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String configKey;
    private String configValue;
    private String configGroup;
    private String description;
    private Long updatedBy;
    private String updatedByName;
    private LocalDateTime updatedAt;
}
