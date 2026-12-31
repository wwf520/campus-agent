package com.cqust.campus.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 办事事项表。
 */
@Data
@TableName("biz_item")
public class BizItem {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long categoryId;
    private String itemCode;
    private String itemName;
    private String summary;
    private String applicableDesc;
    private Long handlerOrgId;
    private String timeLimit;
    private Integer expectedDays;
    private Integer onlineAvailable;
    private String offlineChannel;
    private String detail;
    /** 动态表单字段配置 JSON（P3-05）。 */
    private String formSchema;
    /** 学院 Word 申请表模板对象存储路径。 */
    private String templateFilePath;
    /** 模板提取字段映射 JSON：[{key,label,type,loc}] */
    private String templateFields;
    private String matchKeywords;
    /** 适用学年（如 2025-2026，P4-02 版本管理）。 */
    private String academicYear;
    /** 配置版本号（P4-02）。 */
    private Integer version;
    private Integer status;
    private Integer sortNo;
    private Long createdBy;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
