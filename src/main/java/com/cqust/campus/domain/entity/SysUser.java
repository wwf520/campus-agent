package com.cqust.campus.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 用户表（学生/教师/管理员），学籍字段即流程匹配槽位来源。
 */
@Data
@TableName("sys_user")
public class SysUser {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String studentNo;
    private String workNo;
    private String passwordHash;
    private String realName;
    private Integer gender;
    private String phone;
    private String email;
    private Long orgId;
    /** 辅导员（STAFF 用户ID），学生办件审批归属。 */
    private Long counselorId;
    private String major;
    private String grade;
    private String className;
    private Integer enrollmentYear;
    private String studentStatus;
    private Integer difficultyLevel;
    private String avatarUrl;
    private Integer status;
    private LocalDateTime lastLoginAt;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
