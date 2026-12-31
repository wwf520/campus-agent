package com.cqust.campus.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 评测用例表：问题、标准答案与依据条款（expected_chunks JSON）。
 */
@Data
@TableName("eval_case")
public class EvalCase {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String question;
    private String expectedAnswer;
    /** JSON 数组：[{"docTitle":"...","clauseNo":"第二条","chunkId":17}] */
    private String expectedChunks;
    private String expectedIntent;
    private String category;
    private Integer status;
    private Long createdBy;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
