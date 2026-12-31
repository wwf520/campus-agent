-- =============================================================
-- E1 办件学年字段：支持按 (user, item, academic_year) 去重
-- =============================================================

USE ca;

ALTER TABLE biz_application
  ADD COLUMN academic_year VARCHAR(16) NULL COMMENT '申请学年（提交时取事项配置学年）' AFTER item_id;

UPDATE biz_application a
JOIN biz_item i ON i.id = a.item_id
SET a.academic_year = i.academic_year
WHERE a.academic_year IS NULL;
