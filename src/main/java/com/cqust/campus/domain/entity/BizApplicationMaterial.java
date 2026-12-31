package com.cqust.campus.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 办件材料确认表：辅导员/审批人确认学生线下纸质材料是否已提交。
 * status：0 待确认、1 已提交、2 未提交。
 */
@Data
@TableName("biz_application_material")
public class BizApplicationMaterial {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long applicationId;
    private Long materialId;
    private Long attachmentId;
    private Integer status;
    private String verifyRemark;
    private Long confirmUserId;
    private LocalDateTime confirmedAt;
    private LocalDateTime uploadedAt;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
