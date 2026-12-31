package com.cqust.campus.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 未命中问题聚合表：按问题归一化哈希聚类，记录频次与处理状态。
 */
@Data
@TableName("unmatched_question")
public class UnmatchedQuestion {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String question;
    private String questionHash;
    /** 1=无召回 2=低置信 3=无匹配流程 */
    private Integer reason;
    private Integer occurCount;
    private LocalDateTime firstSeenAt;
    private LocalDateTime lastSeenAt;
    /** 0=待处理 1=已处理 2=已忽略 */
    private Integer status;
    private String handleNote;
    private Long handledBy;
    private LocalDateTime updatedAt;
}
