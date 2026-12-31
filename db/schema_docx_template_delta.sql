-- 学院 Word 申请表模板（提取字段 → 表单回填原文档）
USE ca;

ALTER TABLE biz_item
  ADD COLUMN template_file_path VARCHAR(500) NULL COMMENT 'Word 模板对象存储路径' AFTER form_schema,
  ADD COLUMN template_fields JSON NULL COMMENT '模板提取字段映射：[{key,label,type,loc}]' AFTER template_file_path;
