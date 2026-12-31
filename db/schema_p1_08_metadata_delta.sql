-- =============================================================
-- P1-08 元数据预过滤增量脚本
-- 在已导入 schema_mysql.sql 的库上执行（本机库 ca）
-- 给 kb_document 增加 学年 / 培养层次 / 学院 / 适用对象 四个检索过滤维度
-- =============================================================

ALTER TABLE kb_document
  ADD COLUMN academic_year     VARCHAR(16)  NULL COMMENT '适用学年，如 2025-2026' AFTER category,
  ADD COLUMN education_level   VARCHAR(32)  NULL COMMENT '培养层次：专科/本科/研究生' AFTER academic_year,
  ADD COLUMN college           VARCHAR(64)  NULL COMMENT '适用学院（NULL=全校）' AFTER education_level,
  ADD COLUMN applicable_object VARCHAR(128) NULL COMMENT '文档级适用对象' AFTER college,
  ADD KEY idx_meta_filter (academic_year, education_level, college);
