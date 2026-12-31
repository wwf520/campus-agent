-- =============================================================
-- P3-05 动态表单增量脚本：事项表增加 form_schema JSON 配置
-- =============================================================

ALTER TABLE biz_item
  ADD COLUMN form_schema JSON NULL COMMENT '动态表单字段配置（P3-05）' AFTER detail;
