package com.cqust.campus.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 评测结果表：按 用例 × 方案 记录命中与耗时。
 */
@Data
@TableName("eval_result")
public class EvalResult {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long caseId;
    private String scheme;
    private String batchNo;
    private Integer retrievalHit;
    private Integer answerCorrect;
    private Integer citationCorrect;
    private Integer intentCorrect;
    private Integer latencyMs;
    private LocalDateTime createdAt;
}
