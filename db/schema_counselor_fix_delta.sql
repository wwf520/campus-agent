-- =============================================================
-- C5 / C8 数据修正：
-- 1) 学籍状态枚举统一：在籍 -> 在读（在读/休学/复学/保留学籍/退学/毕业）
-- 2) 辅导员未设置所属学院时，按其名下学生的学院补齐（满足“辅导员须与学生同学院”校验）
-- =============================================================

USE ca;

UPDATE sys_user SET student_status = '在读' WHERE student_status = '在籍';

UPDATE sys_user c
JOIN (
  SELECT counselor_id, MIN(org_id) AS org_id
  FROM sys_user
  WHERE counselor_id IS NOT NULL AND org_id IS NOT NULL
  GROUP BY counselor_id
) s ON s.counselor_id = c.id
SET c.org_id = s.org_id
WHERE c.org_id IS NULL;
