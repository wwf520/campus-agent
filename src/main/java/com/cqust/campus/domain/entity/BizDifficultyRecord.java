package com.cqust.campus.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 家庭经济困难认定记录表（C3）：保留学年/等级/认定人/时间/备注。
 */
@Data
@TableName("biz_difficulty_record")
public class BizDifficultyRecord {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long studentId;
    private String academicYear;
    private Integer difficultyLevel;
    private Long recognizedBy;
    private LocalDateTime recognizedAt;
    private String remark;
    private LocalDateTime createdAt;
}
