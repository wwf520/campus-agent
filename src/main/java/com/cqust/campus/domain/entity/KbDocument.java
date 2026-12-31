package com.cqust.campus.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 政策文件表。
 */
@Data
@TableName("kb_document")
public class KbDocument {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String title;
    private String docNo;
    private String category;
    /** P1-08 元数据过滤维度：适用学年、培养层次、适用学院、文档级适用对象。 */
    private String academicYear;
    private String educationLevel;
    private String college;
    private String applicableObject;
    private Long sourceOrgId;
    private String fileType;
    private String fileUrl;
    private LocalDate effectiveDate;
    private LocalDate expireDate;
    private String version;
    /** 1=生效 0=未生效（草稿/待审核/已失效）。 */
    private Integer status;
    private Integer chunkCount;
    private LocalDateTime publishedAt;
    private Long createdBy;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
