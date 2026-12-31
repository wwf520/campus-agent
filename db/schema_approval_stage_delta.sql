-- 审批阶段承办部门与 STAFF 菜单（2026-12-15）
-- 助学金：第2步 学院初审→计算机科学与工程学院(1)；第3步 学校复审、第4步 结果公示→学生工作处(2)；第5步 资助发放→学生资助管理中心(3)
UPDATE biz_item_step SET handler_org_id = 1 WHERE item_id = 1 AND step_no = 2;
UPDATE biz_item_step SET handler_org_id = 2 WHERE item_id = 1 AND step_no IN (3, 4);
UPDATE biz_item_step SET handler_org_id = 3 WHERE item_id = 1 AND step_no = 5;
-- 请假：第3步 学院备案→计算机科学与工程学院(1)；第2步 辅导员审批不配承办部门，由学生辅导员处理
UPDATE biz_item_step SET handler_org_id = 1 WHERE item_id = 2 AND step_no = 3;
UPDATE biz_item_step SET handler_org_id = NULL WHERE item_id = 2 AND step_no = 2;
-- STAFF 角色菜单：智能咨询、我的办件、政策知识库、帮助与反馈
INSERT INTO sys_role_menu (role_id, menu_id, created_at)
SELECT 2, m.id, NOW() FROM sys_menu m
WHERE m.id IN (1, 3, 4, 6)
  AND NOT EXISTS (SELECT 1 FROM sys_role_menu rm WHERE rm.role_id = 2 AND rm.menu_id = m.id);
