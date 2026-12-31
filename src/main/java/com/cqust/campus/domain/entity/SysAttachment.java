package com.cqust.campus.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 附件表（材料文件/模板/知识库源文件统一存储）。
 */
@Data
@TableName("sys_attachment")
public class SysAttachment {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String bizType;
    private Long bizId;
    private String fileName;
    private String storagePath;
    private Long fileSize;
    private String mimeType;
    private Long uploaderId;
    private LocalDateTime createdAt;
}
