-- =============================================================
-- C3 家庭经济困难认定记录：保留学年/等级/认定人/时间/备注，sys_user.difficulty_level 为当前有效值
-- =============================================================

USE ca;

CREATE TABLE IF NOT EXISTS biz_difficulty_record (
  id               BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '记录ID',
  student_id       BIGINT UNSIGNED NOT NULL COMMENT '学生用户ID，关联 sys_user.id',
  academic_year    VARCHAR(16)     NOT NULL COMMENT '认定学年，如 2025-2026',
  difficulty_level TINYINT UNSIGNED NOT NULL COMMENT '困难等级：0未认定 1一般困难 2困难 3特别困难',
  recognized_by    BIGINT UNSIGNED NULL COMMENT '认定人用户ID（辅导员/管理员）',
  recognized_at    DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '认定时间',
  remark           VARCHAR(500)    NULL COMMENT '认定备注',
  created_at       DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (id),
  KEY idx_student_year (student_id, academic_year),
  CONSTRAINT fk_dr_student FOREIGN KEY (student_id) REFERENCES sys_user (id) ON DELETE CASCADE
) ENGINE = InnoDB COMMENT = '家庭经济困难认定记录表';
