-- P4-02 流程配置管理：事项学年与版本字段（MySQL 8）
USE ca;

ALTER TABLE biz_item
  ADD COLUMN academic_year VARCHAR(16) NOT NULL DEFAULT '2025-2026' COMMENT '适用学年' AFTER match_keywords,
  ADD COLUMN version INT NOT NULL DEFAULT 1 COMMENT '配置版本号' AFTER academic_year;

-- 回填演示数据学年（默认值已完成，此处显式声明便于阅读）
UPDATE biz_item SET academic_year = '2025-2026' WHERE academic_year = '';

-- 补充职能部门与事项主办部门（保证配置完整度 100% 可用于演示）
INSERT IGNORE INTO sys_org (parent_id, org_name, org_type, sort_no)
VALUES (0, '学生工作处', 2, 10), (0, '学生资助管理中心', 2, 11);

UPDATE biz_item
SET handler_org_id = (SELECT id FROM sys_org WHERE org_name = '学生资助管理中心')
WHERE item_code = 'NATIONAL_GRANT';

UPDATE biz_item
SET handler_org_id = (SELECT id FROM sys_org WHERE org_name = '学生工作处')
WHERE item_code = 'LEAVE_APPLY';
